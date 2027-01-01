package dk.helitrack.adapter.out.messaging;

import dk.helitrack.adapter.out.messaging.proto.v1.SurveillanceRawEvent;
import dk.helitrack.domain.model.PositionReport;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringSerializer;

/**
 * Idempotent Kafka producer publishing validated {@link PositionReport} records as versioned
 * Protobuf v1 payloads onto {@link HeliTrackTopics#SURVEILLANCE_RAW} keyed by canonical {@code
 * Icao24} (Sub-Task 2.1.3, HT-EVT-01, HT-EVT-02).
 *
 * <p>Configured with {@code enable.idempotence=true}, {@code acks=all}, {@code
 * retries=Integer.MAX_VALUE}, and {@code max.in.flight.requests.per.connection=5} so broker-side
 * retries never reorder or duplicate records within a partition.
 */
public class SurveillanceRawKafkaProducer implements AutoCloseable {

  private final Producer<String, byte[]> producer;

  public SurveillanceRawKafkaProducer(String bootstrapServers) {
    this(new KafkaProducer<>(idempotentProducerProperties(bootstrapServers)));
  }

  public SurveillanceRawKafkaProducer(Producer<String, byte[]> producer) {
    this.producer = Objects.requireNonNull(producer, "producer must not be null");
  }

  /** Builds the canonical idempotent producer configuration for Protobuf {@code byte[]} values. */
  public static Properties idempotentProducerProperties(String bootstrapServers) {
    Objects.requireNonNull(bootstrapServers, "bootstrapServers must not be null");
    Properties props = new Properties();
    props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
    props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
    props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, ByteArraySerializer.class.getName());
    props.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, "true");
    props.put(ProducerConfig.ACKS_CONFIG, "all");
    props.put(ProducerConfig.RETRIES_CONFIG, Integer.toString(Integer.MAX_VALUE));
    props.put(ProducerConfig.MAX_IN_FLIGHT_REQUESTS_PER_CONNECTION, "5");
    return props;
  }

  /** Publishes one validated {@link PositionReport} keyed by its canonical {@code Icao24}. */
  public CompletableFuture<RecordMetadata> publish(PositionReport report) {
    return publish(report, null);
  }

  /**
   * Publishes one validated {@link PositionReport} together with the aircraft's ADS-B emitter
   * category in OpenSky numbering, or {@code null} if it is not known (Sub-Task 3.2.6).
   */
  public CompletableFuture<RecordMetadata> publish(PositionReport report, Integer emitterCategory) {
    Objects.requireNonNull(report, "report must not be null");
    String key = HeliTrackTopics.partitionKey(report.icao24());
    SurveillanceRawEvent event = SurveillanceEventMapper.toProto(report);
    if (emitterCategory != null) {
      event = event.toBuilder().setEmitterCategory(emitterCategory).build();
    }
    byte[] payload = event.toByteArray();
    ProducerRecord<String, byte[]> record =
        new ProducerRecord<>(HeliTrackTopics.SURVEILLANCE_RAW, key, payload);

    CompletableFuture<RecordMetadata> future = new CompletableFuture<>();
    producer.send(
        record,
        (metadata, exception) -> {
          if (exception != null) {
            future.completeExceptionally(exception);
          } else {
            future.complete(metadata);
          }
        });
    return future;
  }

  /** Publishes an ordered batch of reports and flushes the producer buffer. */
  public List<CompletableFuture<RecordMetadata>> publishBatch(List<PositionReport> reports) {
    Objects.requireNonNull(reports, "reports must not be null");
    List<CompletableFuture<RecordMetadata>> futures = new ArrayList<>(reports.size());
    for (PositionReport report : reports) {
      futures.add(publish(report));
    }
    producer.flush();
    return futures;
  }

  @Override
  public void close() {
    producer.close();
  }
}
