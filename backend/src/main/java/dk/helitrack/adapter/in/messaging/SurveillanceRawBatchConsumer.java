package dk.helitrack.adapter.in.messaging;

import com.google.protobuf.InvalidProtocolBufferException;
import dk.helitrack.adapter.out.messaging.DeadLetterPublisher;
import dk.helitrack.adapter.out.messaging.HeliTrackTopics;
import dk.helitrack.adapter.out.messaging.SurveillanceEventMapper;
import dk.helitrack.adapter.out.messaging.proto.v1.SurveillanceRawEvent;
import dk.helitrack.application.surveillance.PositionReportBatchStore;
import dk.helitrack.application.surveillance.PositionReportBatchStore.BatchPersistResult;
import dk.helitrack.domain.model.DomainValidationException;
import dk.helitrack.domain.model.PositionReport;
import java.time.Duration;
import java.time.Instant;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Batched Kafka consumer for {@link HeliTrackTopics#SURVEILLANCE_RAW} providing:
 *
 * <ol>
 *   <li>Effectively-once persistence into PostGIS via atomic {@code ON CONFLICT DO NOTHING} batch
 *       upserts followed by synchronous {@code commitSync} (Sub-Task 2.1.3, HT-EVT-02).
 *   <li>Bounded retries and dead-letter isolation onto {@link HeliTrackTopics#SURVEILLANCE_RAW_DLT}
 *       so a malformed Protobuf or domain-invalid event never stalls the live surveillance stream
 *       (Sub-Task 2.1.4, HT-EVT-03).
 * </ol>
 */
public class SurveillanceRawBatchConsumer implements AutoCloseable {

  private static final Logger log = LoggerFactory.getLogger(SurveillanceRawBatchConsumer.class);

  private final Consumer<String, byte[]> consumer;
  private final PositionReportBatchStore batchStore;
  private final Runnable afterPersistBeforeCommitHook;
  private final DeadLetterPublisher deadLetterPublisher;
  private final RetryPolicy retryPolicy;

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
        () -> {},
        null,
        RetryPolicy.DEFAULT);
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
        afterPersistBeforeCommitHook,
        null,
        RetryPolicy.DEFAULT);
  }

  public SurveillanceRawBatchConsumer(
      String bootstrapServers,
      String groupId,
      String clientId,
      int maxPollRecords,
      PositionReportBatchStore batchStore,
      DeadLetterPublisher deadLetterPublisher,
      RetryPolicy retryPolicy) {
    this(
        new KafkaConsumer<>(
            batchedConsumerProperties(bootstrapServers, groupId, clientId, maxPollRecords)),
        batchStore,
        () -> {},
        deadLetterPublisher,
        retryPolicy);
  }

  public SurveillanceRawBatchConsumer(
      Consumer<String, byte[]> consumer,
      PositionReportBatchStore batchStore,
      Runnable afterPersistBeforeCommitHook,
      DeadLetterPublisher deadLetterPublisher,
      RetryPolicy retryPolicy) {
    this.consumer = Objects.requireNonNull(consumer, "consumer must not be null");
    this.batchStore = Objects.requireNonNull(batchStore, "batchStore must not be null");
    this.afterPersistBeforeCommitHook =
        Objects.requireNonNull(
            afterPersistBeforeCommitHook, "afterPersistBeforeCommitHook must not be null");
    this.deadLetterPublisher = deadLetterPublisher;
    this.retryPolicy = Objects.requireNonNull(retryPolicy, "retryPolicy must not be null");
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
   * Polls a single batch, persists all valid reports atomically and idempotently, routes any
   * malformed record to the dead-letter topic after bounded retries, and commits offsets.
   */
  public BatchPersistResult pollAndPersistOnce(Duration pollTimeout) {
    return pollAndProcessOnce(pollTimeout).persisted();
  }

  /**
   * Polls a single batch and returns both PostGIS persistence counters and dead-lettered count.
   */
  public BatchProcessResult pollAndProcessOnce(Duration pollTimeout) {
    ConsumerRecords<String, byte[]> records = consumer.poll(pollTimeout);
    if (records.isEmpty()) {
      return BatchProcessResult.EMPTY;
    }

    List<PositionReport> validReports = new ArrayList<>(records.count());
    Map<TopicPartition, OffsetAndMetadata> nextOffsets = new HashMap<>();
    int deadLettered = 0;

    for (ConsumerRecord<String, byte[]> record : records) {
      PositionReport decoded = decodeWithBoundedRetries(record);
      if (decoded != null) {
        validReports.add(decoded);
      } else {
        deadLettered++;
      }
      nextOffsets.put(
          new TopicPartition(record.topic(), record.partition()),
          new OffsetAndMetadata(record.offset() + 1L));
    }

    BatchPersistResult persistResult =
        validReports.isEmpty() ? BatchPersistResult.EMPTY : batchStore.persistBatch(validReports);
    afterPersistBeforeCommitHook.run();
    consumer.commitSync(nextOffsets);
    return new BatchProcessResult(persistResult, deadLettered);
  }

  private PositionReport decodeWithBoundedRetries(ConsumerRecord<String, byte[]> record) {
    RuntimeException lastFailure = null;

    for (int attempt = 1; attempt <= retryPolicy.maxAttempts(); attempt++) {
      try {
        SurveillanceRawEvent proto = decodeProto(record);
        return SurveillanceEventMapper.toDomain(proto);
      } catch (RuntimeException ex) {
        lastFailure = ex;
        if (attempt < retryPolicy.maxAttempts() && !retryPolicy.backoff().isZero()) {
          sleepQuietly(retryPolicy.backoff());
        }
      }
    }

    if (deadLetterPublisher == null) {
      throw lastFailure;
    }

    String reason = formatFailureReason(lastFailure);
    deadLetterPublisher.publish(
        record, reason, lastFailure, retryPolicy.maxAttempts(), Instant.now());
    log.warn(
        "Isolated poison record from {}-{}@{} to {} after {} attempt(s): {}",
        record.topic(),
        record.partition(),
        record.offset(),
        HeliTrackTopics.SURVEILLANCE_RAW_DLT,
        retryPolicy.maxAttempts(),
        reason);
    return null;
  }

  private static SurveillanceRawEvent decodeProto(ConsumerRecord<String, byte[]> record) {
    if (record.value() == null || record.value().length == 0) {
      throw new IllegalArgumentException(
          String.format(
              "PROTOBUF_EMPTY_PAYLOAD: empty or null payload at %s-%d@%d",
              record.topic(), record.partition(), record.offset()));
    }
    try {
      return SurveillanceRawEvent.parseFrom(record.value());
    } catch (InvalidProtocolBufferException ex) {
      throw new IllegalArgumentException(
          String.format(
              "PROTOBUF_DESERIALIZATION_ERROR: %s at %s-%d@%d",
              ex.getMessage(), record.topic(), record.partition(), record.offset()),
          ex);
    }
  }

  private static String formatFailureReason(Throwable failure) {
    if (failure instanceof DomainValidationException dve) {
      return "DOMAIN_VALIDATION_ERROR[" + dve.rejectionCause() + "]: " + dve.getMessage();
    }
    String message = failure.getMessage();
    return (message != null && !message.isBlank()) ? message : failure.getClass().getSimpleName();
  }

  private static void sleepQuietly(Duration duration) {
    try {
      Thread.sleep(duration.toMillis());
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
    }
  }

  @Override
  public void close() {
    consumer.close();
  }

  /** Combined persistence and dead-letter counters for one polled batch. */
  public record BatchProcessResult(BatchPersistResult persisted, int deadLettered) {
    public static final BatchProcessResult EMPTY =
        new BatchProcessResult(BatchPersistResult.EMPTY, 0);
  }
}
