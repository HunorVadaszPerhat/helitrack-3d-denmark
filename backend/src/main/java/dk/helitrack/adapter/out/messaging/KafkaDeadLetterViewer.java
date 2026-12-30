package dk.helitrack.adapter.out.messaging;

import dk.helitrack.application.surveillance.DeadLetterRecord;
import dk.helitrack.application.surveillance.DeadLetterViewer;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.PartitionInfo;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.StringDeserializer;

/**
 * Read-only Kafka browser for {@link HeliTrackTopics#SURVEILLANCE_RAW_DLT} (Sub-Task 2.1.4,
 * HT-EVT-03).
 *
 * <p>Uses manual {@code assign} + {@code endOffsets} seek-back rather than joining a consumer
 * group, so inspecting dead-lettered records never triggers rebalances or commits offsets.
 */
public class KafkaDeadLetterViewer implements DeadLetterViewer {

  private static final int MAX_PREVIEW_BYTES = 32;
  private static final int MAX_LIMIT = 200;
  private static final HexFormat HEX = HexFormat.of().withUpperCase();

  private final String bootstrapServers;
  private final String deadLetterTopic;

  public KafkaDeadLetterViewer(String bootstrapServers) {
    this(bootstrapServers, HeliTrackTopics.SURVEILLANCE_RAW_DLT);
  }

  public KafkaDeadLetterViewer(String bootstrapServers, String deadLetterTopic) {
    this.bootstrapServers =
        Objects.requireNonNull(bootstrapServers, "bootstrapServers must not be null");
    this.deadLetterTopic =
        Objects.requireNonNull(deadLetterTopic, "deadLetterTopic must not be null");
  }

  @Override
  public List<DeadLetterRecord> recent(int limit) {
    int effectiveLimit = Math.max(1, Math.min(limit, MAX_LIMIT));

    Properties props = new Properties();
    props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
    props.put(ConsumerConfig.CLIENT_ID_CONFIG, "helitrack-dlt-viewer");
    props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
    props.put(
        ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ByteArrayDeserializer.class.getName());
    props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false");
    props.put(ConsumerConfig.MAX_POLL_RECORDS_CONFIG, Integer.toString(effectiveLimit));

    List<DeadLetterRecord> collected = new ArrayList<>();

    try (KafkaConsumer<String, byte[]> consumer = new KafkaConsumer<>(props)) {
      List<PartitionInfo> partitionInfos =
          consumer.partitionsFor(deadLetterTopic, Duration.ofSeconds(3));
      if (partitionInfos == null || partitionInfos.isEmpty()) {
        return List.of();
      }

      List<TopicPartition> partitions =
          partitionInfos.stream()
              .map(info -> new TopicPartition(deadLetterTopic, info.partition()))
              .toList();
      consumer.assign(partitions);

      Map<TopicPartition, Long> beginning = consumer.beginningOffsets(partitions);
      Map<TopicPartition, Long> end = consumer.endOffsets(partitions);

      long totalToRead = 0L;
      for (TopicPartition tp : partitions) {
        long beginOffset = beginning.getOrDefault(tp, 0L);
        long endOffset = end.getOrDefault(tp, 0L);
        long startOffset = Math.max(beginOffset, endOffset - effectiveLimit);
        consumer.seek(tp, startOffset);
        totalToRead += Math.max(0L, endOffset - startOffset);
      }

      if (totalToRead == 0L) {
        return List.of();
      }

      long deadlineNanos = System.nanoTime() + Duration.ofSeconds(3).toNanos();
      while (collected.size() < totalToRead && System.nanoTime() < deadlineNanos) {
        ConsumerRecords<String, byte[]> batch = consumer.poll(Duration.ofMillis(150));
        if (batch.isEmpty()) {
          continue;
        }
        for (ConsumerRecord<String, byte[]> record : batch) {
          collected.add(toDeadLetterRecord(record));
        }
      }
    }

    collected.sort(
        Comparator.comparing(
                DeadLetterRecord::failedAt, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(DeadLetterRecord::dltOffset, Comparator.reverseOrder()));

    return collected.size() > effectiveLimit
        ? List.copyOf(collected.subList(0, effectiveLimit))
        : List.copyOf(collected);
  }

  private static DeadLetterRecord toDeadLetterRecord(ConsumerRecord<String, byte[]> record) {
    String reason = DeadLetterHeaders.getUtf8(record.headers(), DeadLetterHeaders.REASON);
    String exceptionClass =
        DeadLetterHeaders.getUtf8(record.headers(), DeadLetterHeaders.EXCEPTION_CLASS);
    String originalTopic =
        DeadLetterHeaders.getUtf8(record.headers(), DeadLetterHeaders.ORIGINAL_TOPIC);
    Integer originalPartition =
        parseIntOrNull(
            DeadLetterHeaders.getUtf8(record.headers(), DeadLetterHeaders.ORIGINAL_PARTITION));
    Long originalOffset =
        parseLongOrNull(
            DeadLetterHeaders.getUtf8(record.headers(), DeadLetterHeaders.ORIGINAL_OFFSET));
    Integer attempts =
        parseIntOrNull(DeadLetterHeaders.getUtf8(record.headers(), DeadLetterHeaders.ATTEMPTS));
    Instant failedAt =
        parseInstantOrNull(
            DeadLetterHeaders.getUtf8(record.headers(), DeadLetterHeaders.FAILED_AT));

    byte[] value = record.value();
    int size = value != null ? value.length : 0;
    String preview = formatHexPreview(value);

    return new DeadLetterRecord(
        record.partition(),
        record.offset(),
        record.key(),
        reason,
        exceptionClass,
        originalTopic,
        originalPartition,
        originalOffset,
        attempts,
        failedAt,
        size,
        preview);
  }

  private static String formatHexPreview(byte[] value) {
    if (value == null || value.length == 0) {
      return "";
    }
    int len = Math.min(value.length, MAX_PREVIEW_BYTES);
    String hex = HEX.formatHex(value, 0, len);
    return value.length > MAX_PREVIEW_BYTES ? hex + "..." : hex;
  }

  private static Integer parseIntOrNull(String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    try {
      return Integer.valueOf(value);
    } catch (NumberFormatException ex) {
      return null;
    }
  }

  private static Long parseLongOrNull(String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    try {
      return Long.valueOf(value);
    } catch (NumberFormatException ex) {
      return null;
    }
  }

  private static Instant parseInstantOrNull(String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    try {
      return Instant.parse(value);
    } catch (Exception ex) {
      return null;
    }
  }
}
