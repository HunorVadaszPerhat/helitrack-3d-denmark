package dk.helitrack.adapter.out.messaging;

import dk.helitrack.domain.model.Icao24;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.config.TopicConfig;

/**
 * Authoritative Kafka 4.4.0 topic, partition, key, and retention definitions documented in
 * ADR-0005 (Sub-Task 2.1.1, HT-EVT-01).
 *
 * <p>All three core topics are co-partitioned ({@value #DEFAULT_PARTITIONS} partitions) and keyed
 * by canonical uppercase 6-character {@link Icao24#hex()} so every event for one aircraft lands on
 * the same partition across the entire pipeline.
 */
public final class HeliTrackTopics {

  public static final String SURVEILLANCE_RAW = "surveillance.raw";
  public static final String SURVEILLANCE_RAW_DLT = "surveillance.raw.dlt";
  public static final String TRACK_STATE = "track.state";
  public static final String ALERT_EVENT = "alert.event";

  public static final int DEFAULT_PARTITIONS = 6;
  public static final short DEFAULT_REPLICATION_FACTOR = 1;

  /** 48 hours minimum tracking retention on surveillance.raw (EU SPA.HOFO guidance). */
  public static final Duration SURVEILLANCE_RAW_RETENTION = Duration.ofHours(48);

  /** 14 days retention on surveillance.raw.dlt so engineers can investigate malformed frames. */
  public static final Duration SURVEILLANCE_RAW_DLT_RETENTION = Duration.ofDays(14);

  /** 24 hours retention with log compaction on track.state. */
  public static final Duration TRACK_STATE_RETENTION = Duration.ofHours(24);

  /** 30 days retention for immutable alert state transitions on alert.event. */
  public static final Duration ALERT_EVENT_RETENTION = Duration.ofDays(30);

  private HeliTrackTopics() {}

  /** Returns the canonical Kafka partition key for an aircraft (uppercase 6-hex ICAO24). */
  public static String partitionKey(Icao24 icao24) {
    return Objects.requireNonNull(icao24, "icao24 must not be null").hex();
  }

  public static NewTopic surveillanceRawTopic(int partitions, short replicationFactor) {
    return new NewTopic(SURVEILLANCE_RAW, partitions, replicationFactor)
        .configs(
            Map.of(
                TopicConfig.RETENTION_MS_CONFIG,
                String.valueOf(SURVEILLANCE_RAW_RETENTION.toMillis()),
                TopicConfig.CLEANUP_POLICY_CONFIG,
                TopicConfig.CLEANUP_POLICY_DELETE));
  }

  public static NewTopic surveillanceRawDltTopic(int partitions, short replicationFactor) {
    return new NewTopic(SURVEILLANCE_RAW_DLT, partitions, replicationFactor)
        .configs(
            Map.of(
                TopicConfig.RETENTION_MS_CONFIG,
                String.valueOf(SURVEILLANCE_RAW_DLT_RETENTION.toMillis()),
                TopicConfig.CLEANUP_POLICY_CONFIG,
                TopicConfig.CLEANUP_POLICY_DELETE));
  }

  public static NewTopic trackStateTopic(int partitions, short replicationFactor) {
    return new NewTopic(TRACK_STATE, partitions, replicationFactor)
        .configs(
            Map.of(
                TopicConfig.RETENTION_MS_CONFIG,
                String.valueOf(TRACK_STATE_RETENTION.toMillis()),
                TopicConfig.CLEANUP_POLICY_CONFIG,
                TopicConfig.CLEANUP_POLICY_COMPACT + "," + TopicConfig.CLEANUP_POLICY_DELETE));
  }

  public static NewTopic alertEventTopic(int partitions, short replicationFactor) {
    return new NewTopic(ALERT_EVENT, partitions, replicationFactor)
        .configs(
            Map.of(
                TopicConfig.RETENTION_MS_CONFIG,
                String.valueOf(ALERT_EVENT_RETENTION.toMillis()),
                TopicConfig.CLEANUP_POLICY_CONFIG,
                TopicConfig.CLEANUP_POLICY_DELETE));
  }

  /** Returns all core ADR-0005 topics (plus surveillance.raw.dlt) with default partitions and RF. */
  public static List<NewTopic> allCoreTopics() {
    return List.of(
        surveillanceRawTopic(DEFAULT_PARTITIONS, DEFAULT_REPLICATION_FACTOR),
        surveillanceRawDltTopic(DEFAULT_PARTITIONS, DEFAULT_REPLICATION_FACTOR),
        trackStateTopic(DEFAULT_PARTITIONS, DEFAULT_REPLICATION_FACTOR),
        alertEventTopic(DEFAULT_PARTITIONS, DEFAULT_REPLICATION_FACTOR));
  }
}
