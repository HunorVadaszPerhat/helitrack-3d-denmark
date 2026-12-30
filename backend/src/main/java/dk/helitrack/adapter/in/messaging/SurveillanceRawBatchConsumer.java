package dk.helitrack.adapter.in.messaging;

import com.google.protobuf.InvalidProtocolBufferException;
import dk.helitrack.adapter.out.messaging.HeliTrackTopics;
import dk.helitrack.adapter.out.messaging.SurveillanceEventMapper;
import dk.helitrack.adapter.out.messaging.proto.v1.SurveillanceRawEvent;
import dk.helitrack.application.surveillance.PositionReportBatchStore;
import dk.helitrack.application.surveillance.PositionReportBatchStore.BatchPersistResult;
import dk.helitrack.domain.model.PositionReport;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.CooperativeStickyAssignor;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.StringDeserializer;

/**
 * Batched Kafka consumer for {@link HeliTrackTopics#SURVEILLANCE_RAW} providing effectively-once
 * persistence into PostGIS (Sub-Task 2.1.3, HT-EVT-02):
 *
 * <ol>
 *   <li>Polls up to {@code maxPollRecords} Protobuf v1 events with {@code enable.auto.commit=false}.
 *   <li>Decodes and validates every event into a domain {@link PositionReport}.
 *   <li>Persists the entire batch in a single atomic PostgreSQL transaction via {@link
 *       PositionReportBatchStore#persistBatch(List)} using {@code ON CONFLICT (icao24, source_id,
 *       time_of_applicability) DO NOTHING}.
 *   <li>Commits the exact highest processed offset per partition synchronously via {@code
 *       commitSync(offsets)} <b>only after</b> the database transaction has committed.
 * </ol>
 *
 * <p>If this consumer is killed before the DB commit, PostgreSQL rolls back and Kafka offsets remain
 * uncommitted so the replacement consumer re-reads the batch with zero gaps. If killed after the DB
 * commit but before {@code commitSync}, the replacement consumer re-reads the batch and the natural
 * key deduplicates every already-stored row with zero duplicates.
 */
public class SurveillanceRawBatchConsumer implements AutoCloseable {

  private final Consumer<String, byte[]> consumer;
  private final PositionReportBatchStore batchStore;
  private final Runnable afterPersistBeforeCommitHook;

  public SurveillanceRawBatchConsumer(
      String bootstrapServers,
      String groupId,
      String clientId,
      int maxPollRecords,
      PositionReportBatchStore batchStore) {
    this(
        new KafkaConsumer<>(
            batchedConsumerProperties(bootstrapServers, groupId, clientId, maxPollRecords)),
        batchStore,
        () -> {});
  }

  public SurveillanceRawBatchConsumer(
      String bootstrapServers,
      String groupId,
      String clientId,
      int maxPollRecords,
      PositionReportBatchStore batchStore,
      Runnable afterPersistBeforeCommitHook) {
    this(
        new KafkaConsumer<>(
            batchedConsumerProperties(bootstrapServers, groupId, clientId, maxPollRecords)),
        batchStore,
        afterPersistBeforeCommitHook);
  }

  public SurveillanceRawBatchConsumer(
      Consumer<String, byte[]> consumer,
      PositionReportBatchStore batchStore,
      Runnable afterPersistBeforeCommitHook) {
    this.consumer = Objects.requireNonNull(consumer, "consumer must not be null");
    this.batchStore = Objects.requireNonNull(batchStore, "batchStore must not be null");
    this.afterPersistBeforeCommitHook =
        Objects.requireNonNull(
            afterPersistBeforeCommitHook, "afterPersistBeforeCommitHook must not be null");
  }

  /** Builds the manual-commit, cooperative-sticky batched consumer configuration. */
  public static Properties batchedConsumerProperties(
      String bootstrapServers, String groupId, String clientId, int maxPollRecords) {
    if (maxPollRecords < 1) {
      throw new IllegalArgumentException("maxPollRecords must be >= 1");
    }
    Properties props = new Properties();
    props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
    props.put(ConsumerConfig.GROUP_ID_CONFIG, groupId);
    props.put(ConsumerConfig.CLIENT_ID_CONFIG, clientId);
    props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
    props.put(
        ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ByteArrayDeserializer.class.getName());
    props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
    props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false");
    props.put(ConsumerConfig.MAX_POLL_RECORDS_CONFIG, Integer.toString(maxPollRecords));
    props.put(
        ConsumerConfig.PARTITION_ASSIGNMENT_STRATEGY_CONFIG,
        CooperativeStickyAssignor.class.getName());
    return props;
  }

  /** Subscribes this consumer to {@link HeliTrackTopics#SURVEILLANCE_RAW}. */
  public void subscribe() {
    consumer.subscribe(List.of(HeliTrackTopics.SURVEILLANCE_RAW));
  }

  /**
   * Polls a single batch, persists all reports atomically and idempotently, then synchronously
   * commits Kafka offsets.
   */
  public BatchPersistResult pollAndPersistOnce(Duration pollTimeout) {
    ConsumerRecords<String, byte[]> records = consumer.poll(pollTimeout);
    if (records.isEmpty()) {
      return BatchPersistResult.EMPTY;
    }

    List<PositionReport> reports = new ArrayList<>(records.count());
    Map<TopicPartition, OffsetAndMetadata> nextOffsets = new HashMap<>();

    for (ConsumerRecord<String, byte[]> record : records) {
      SurveillanceRawEvent proto = decode(record);
      reports.add(SurveillanceEventMapper.toDomain(proto));
      nextOffsets.put(
          new TopicPartition(record.topic(), record.partition()),
          new OffsetAndMetadata(record.offset() + 1L));
    }

    BatchPersistResult result = batchStore.persistBatch(reports);
    afterPersistBeforeCommitHook.run();
    consumer.commitSync(nextOffsets);
    return result;
  }

  private static SurveillanceRawEvent decode(ConsumerRecord<String, byte[]> record) {
    try {
      return SurveillanceRawEvent.parseFrom(record.value());
    } catch (InvalidProtocolBufferException ex) {
      throw new IllegalArgumentException(
          String.format(
              "Failed to decode SurveillanceRawEvent at %s-%d@%d",
              record.topic(), record.partition(), record.offset()),
          ex);
    }
  }

  @Override
  public void close() {
    consumer.close();
  }
}
