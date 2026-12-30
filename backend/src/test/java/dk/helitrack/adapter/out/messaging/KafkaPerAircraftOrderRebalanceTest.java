package dk.helitrack.adapter.out.messaging;

import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.domain.model.Icao24;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.Config;
import org.apache.kafka.clients.admin.TopicDescription;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRebalanceListener;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.CooperativeStickyAssignor;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.config.ConfigResource;
import org.apache.kafka.common.config.TopicConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Verifies Sub-Task 2.1.1 (Topic design) and requirement HT-EVT-01 against a real Apache Kafka
 * 4.4.0 KRaft container:
 *
 * <ul>
 *   <li>All three ADR-0005 topics ({@code surveillance.raw}, {@code track.state}, {@code
 *       alert.event}) are created with 6 co-partitioned partitions and exact retention/cleanup
 *       configs.
 *   <li>Per-aircraft event order survives a live mid-stream consumer group rebalance
 *       ({@link CooperativeStickyAssignor} + synchronous offset commit on partition revocation).
 * </ul>
 */
@Testcontainers
class KafkaPerAircraftOrderRebalanceTest {

  private static final Logger log =
      LoggerFactory.getLogger(KafkaPerAircraftOrderRebalanceTest.class);

  private static final List<Icao24> DANISH_FLEET =
      List.of(
          Icao24.of("458801"),
          Icao24.of("458802"),
          Icao24.of("458803"),
          Icao24.of("458804"),
          Icao24.of("458805"),
          Icao24.of("458806"));

  @Container
  static final KafkaContainer KAFKA =
      new KafkaContainer(DockerImageName.parse("apache/kafka:4.4.0"));

  @Test
  void coreTopicsMatchAdr0005AndPerAircraftOrderSurvivesConsumerRebalance() throws Exception {
    String bootstrap = KAFKA.getBootstrapServers();

    // 1. Create and verify all three ADR-0005 topics via AdminClient.
    try (AdminClient admin =
        AdminClient.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap))) {
      admin.createTopics(HeliTrackTopics.allCoreTopics()).all().get(15, TimeUnit.SECONDS);

      Map<String, TopicDescription> descriptions =
          admin
              .describeTopics(
                  List.of(
                      HeliTrackTopics.SURVEILLANCE_RAW,
                      HeliTrackTopics.TRACK_STATE,
                      HeliTrackTopics.ALERT_EVENT))
              .allTopicNames()
              .get(15, TimeUnit.SECONDS);

      assertThat(descriptions.get(HeliTrackTopics.SURVEILLANCE_RAW).partitions())
          .hasSize(HeliTrackTopics.DEFAULT_PARTITIONS);
      assertThat(descriptions.get(HeliTrackTopics.TRACK_STATE).partitions())
          .hasSize(HeliTrackTopics.DEFAULT_PARTITIONS);
      assertThat(descriptions.get(HeliTrackTopics.ALERT_EVENT).partitions())
          .hasSize(HeliTrackTopics.DEFAULT_PARTITIONS);

      ConfigResource rawRes =
          new ConfigResource(ConfigResource.Type.TOPIC, HeliTrackTopics.SURVEILLANCE_RAW);
      ConfigResource trackRes =
          new ConfigResource(ConfigResource.Type.TOPIC, HeliTrackTopics.TRACK_STATE);
      ConfigResource alertRes =
          new ConfigResource(ConfigResource.Type.TOPIC, HeliTrackTopics.ALERT_EVENT);
      Map<ConfigResource, Config> configs =
          admin.describeConfigs(List.of(rawRes, trackRes, alertRes)).all().get(15, TimeUnit.SECONDS);

      assertThat(configs.get(rawRes).get(TopicConfig.RETENTION_MS_CONFIG).value())
          .isEqualTo(String.valueOf(HeliTrackTopics.SURVEILLANCE_RAW_RETENTION.toMillis()));
      assertThat(configs.get(trackRes).get(TopicConfig.CLEANUP_POLICY_CONFIG).value())
          .isEqualTo("compact,delete");
      assertThat(configs.get(alertRes).get(TopicConfig.RETENTION_MS_CONFIG).value())
          .isEqualTo(String.valueOf(HeliTrackTopics.ALERT_EVENT_RETENTION.toMillis()));
    }

    // 2. Run a live two-consumer group rebalance while streaming 10 ordered events per aircraft.
    int eventsPerAircraft = 10;
    int totalEvents = DANISH_FLEET.size() * eventsPerAircraft;
    String groupId = "helitrack-order-rebalance-test";

    Map<String, List<Integer>> observedSequences = new ConcurrentHashMap<>();
    for (Icao24 aircraft : DANISH_FLEET) {
      observedSequences.put(aircraft.hex(), Collections.synchronizedList(new ArrayList<>()));
    }

    AtomicInteger totalConsumed = new AtomicInteger(0);
    AtomicInteger consumer1Count = new AtomicInteger(0);
    AtomicInteger consumer2Count = new AtomicInteger(0);
    AtomicInteger revocations = new AtomicInteger(0);
    AtomicBoolean running = new AtomicBoolean(true);

    CountDownLatch consumer1Ready = new CountDownLatch(1);
    CountDownLatch firstWaveConsumed = new CountDownLatch(DANISH_FLEET.size() * 3);
    CountDownLatch consumer2Joined = new CountDownLatch(1);
    CountDownLatch allConsumed = new CountDownLatch(totalEvents);

    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      // Start Consumer 1 first: owns all 6 partitions initially.
      pool.submit(
          () ->
              runConsumer(
                  bootstrap,
                  groupId,
                  "consumer-1",
                  running,
                  consumer1Ready,
                  revocations,
                  observedSequences,
                  consumer1Count,
                  totalConsumed,
                  firstWaveConsumed,
                  allConsumed));

      assertThat(consumer1Ready.await(20, TimeUnit.SECONDS))
          .as("Consumer 1 should receive initial partition assignment")
          .isTrue();

      // Produce first wave (sequences 1..4 per aircraft) while only Consumer 1 is active.
      try (KafkaProducer<String, String> producer = createIdempotentProducer(bootstrap)) {
        for (int seq = 1; seq <= 4; seq++) {
          for (Icao24 aircraft : DANISH_FLEET) {
            producer
                .send(
                    new ProducerRecord<>(
                        HeliTrackTopics.SURVEILLANCE_RAW,
                        HeliTrackTopics.partitionKey(aircraft),
                        String.valueOf(seq)))
                .get(10, TimeUnit.SECONDS);
          }
        }
        producer.flush();

        // Wait until Consumer 1 has processed part of the first wave, then add Consumer 2 to force rebalance!
        assertThat(firstWaveConsumed.await(20, TimeUnit.SECONDS))
            .as("Consumer 1 should process initial wave before rebalance")
            .isTrue();

        pool.submit(
            () ->
                runConsumer(
                    bootstrap,
                    groupId,
                    "consumer-2",
                    running,
                    consumer2Joined,
                    revocations,
                    observedSequences,
                    consumer2Count,
                    totalConsumed,
                    null,
                    allConsumed));

        assertThat(consumer2Joined.await(20, TimeUnit.SECONDS))
            .as("Consumer 2 should trigger rebalance and receive partitions")
            .isTrue();

        // Produce second wave (sequences 5..10 per aircraft) across the rebalanced group.
        for (int seq = 5; seq <= eventsPerAircraft; seq++) {
          for (Icao24 aircraft : DANISH_FLEET) {
            producer
                .send(
                    new ProducerRecord<>(
                        HeliTrackTopics.SURVEILLANCE_RAW,
                        HeliTrackTopics.partitionKey(aircraft),
                        String.valueOf(seq)))
                .get(10, TimeUnit.SECONDS);
          }
        }
        producer.flush();
      }

      assertThat(allConsumed.await(30, TimeUnit.SECONDS))
          .as("All %d events should be consumed across the rebalanced group", totalEvents)
          .isTrue();
    } finally {
      running.set(false);
      pool.shutdown();
      if (!pool.awaitTermination(10, TimeUnit.SECONDS)) {
        pool.shutdownNow();
      }
    }

    log.info(
        "HT-EVT-01 rebalance check: totalConsumed={}, consumer1={}, consumer2={}, revocations={}",
        totalConsumed.get(),
        consumer1Count.get(),
        consumer2Count.get(),
        revocations.get());

    // 3. Verify a real rebalance happened and BOTH consumers processed events.
    assertThat(revocations.get()).isGreaterThanOrEqualTo(1);
    assertThat(consumer1Count.get()).isPositive();
    assertThat(consumer2Count.get()).isPositive();

    // 4. Verify strict monotonic per-aircraft order (1..10) with zero gaps or reversals (HT-EVT-01).
    List<Integer> expected = List.of(1, 2, 3, 4, 5, 6, 7, 8, 9, 10);
    for (Icao24 aircraft : DANISH_FLEET) {
      assertThat(observedSequences.get(aircraft.hex()))
          .as("Per-aircraft event order for %s must survive rebalance", aircraft.hex())
          .containsExactlyElementsOf(expected);
    }
  }

  private static KafkaProducer<String, String> createIdempotentProducer(String bootstrap) {
    Properties props = new Properties();
    props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap);
    props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
    props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
    props.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, "true");
    props.put(ProducerConfig.ACKS_CONFIG, "all");
    return new KafkaProducer<>(props);
  }

  private static void runConsumer(
      String bootstrap,
      String groupId,
      String clientId,
      AtomicBoolean running,
      CountDownLatch assignedLatch,
      AtomicInteger revocations,
      Map<String, List<Integer>> observedSequences,
      AtomicInteger ownCount,
      AtomicInteger totalCount,
      CountDownLatch waveLatch,
      CountDownLatch allLatch) {

    Properties props = new Properties();
    props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap);
    props.put(ConsumerConfig.GROUP_ID_CONFIG, groupId);
    props.put(ConsumerConfig.CLIENT_ID_CONFIG, clientId);
    props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
    props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
    props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
    props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false");
    props.put(
        ConsumerConfig.PARTITION_ASSIGNMENT_STRATEGY_CONFIG,
        CooperativeStickyAssignor.class.getName());

    Map<TopicPartition, OffsetAndMetadata> processedOffsets = new HashMap<>();

    try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(props)) {
      consumer.subscribe(
          List.of(HeliTrackTopics.SURVEILLANCE_RAW),
          new ConsumerRebalanceListener() {
            @Override
            public void onPartitionsRevoked(Collection<TopicPartition> partitions) {
              if (!partitions.isEmpty()) {
                revocations.incrementAndGet();
                Map<TopicPartition, OffsetAndMetadata> toCommit = new HashMap<>();
                for (TopicPartition tp : partitions) {
                  OffsetAndMetadata om = processedOffsets.remove(tp);
                  if (om != null) {
                    toCommit.put(tp, om);
                  }
                }
                if (!toCommit.isEmpty()) {
                  consumer.commitSync(toCommit);
                }
              }
            }

            @Override
            public void onPartitionsAssigned(Collection<TopicPartition> partitions) {
              if (!partitions.isEmpty()) {
                assignedLatch.countDown();
              }
            }
          });

      while (running.get()) {
        ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(100));
        if (records.isEmpty()) {
          continue;
        }
        for (ConsumerRecord<String, String> record : records) {
          int seq = Integer.parseInt(record.value());
          observedSequences.get(record.key()).add(seq);
          processedOffsets.put(
              new TopicPartition(record.topic(), record.partition()),
              new OffsetAndMetadata(record.offset() + 1));
          ownCount.incrementAndGet();
          totalCount.incrementAndGet();
          if (waveLatch != null) {
            waveLatch.countDown();
          }
          allLatch.countDown();
        }
        consumer.commitSync(processedOffsets);
      }
    } catch (Exception ex) {
      if (running.get()) {
        log.error("Consumer {} failed unexpectedly", clientId, ex);
      }
    }
  }
}
