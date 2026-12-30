package dk.helitrack.adapter.out.persistence;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Manages daily UTC RANGE partitions on {@code helitrack.position_report} (Sub-Task 2.2.1,
 * ADR-0007, HT-TRL-01).
 *
 * <p>Pre-creates upcoming daily partitions and drops expired partitions via metadata-only {@code
 * DROP TABLE} (sub-second, zero vacuum bloat) while strictly enforcing the {@value
 * #MIN_RETENTION_HOURS}-hour minimum retention floor.
 */
@Component
public class PositionPartitionManager {

  private static final Logger log = LoggerFactory.getLogger(PositionPartitionManager.class);

  /** EU SPA.HOFO minimum ground tracking retention floor (HT-TRL-01). */
  public static final long MIN_RETENTION_HOURS = 48L;

  public static final Duration MIN_RETENTION = Duration.ofHours(MIN_RETENTION_HOURS);

  private final JdbcTemplate jdbcTemplate;
  private final Duration configuredRetention;
  private final int lookaheadDays;

  public PositionPartitionManager(
      JdbcTemplate jdbcTemplate,
      @Value("${helitrack.storage.position-retention-hours:720}") long retentionHours,
      @Value("${helitrack.storage.partition-lookahead-days:7}") int lookaheadDays) {
    this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate must not be null");
    this.configuredRetention = validateRetention(Duration.ofHours(retentionHours));
    if (lookaheadDays < 1) {
      throw new IllegalArgumentException("lookaheadDays must be >= 1");
    }
    this.lookaheadDays = lookaheadDays;
  }

  public static Duration validateRetention(Duration retention) {
    Objects.requireNonNull(retention, "retention must not be null");
    if (retention.compareTo(MIN_RETENTION) < 0) {
      throw new IllegalArgumentException(
          "Position retention must be at least "
              + MIN_RETENTION_HOURS
              + " hours (HT-TRL-01), got: "
              + retention);
    }
    return retention;
  }

  public Duration configuredRetention() {
    return configuredRetention;
  }

  public int lookaheadDays() {
    return lookaheadDays;
  }

  /** Idempotently creates daily UTC partitions for every date in {@code [fromDay, toDay]}. */
  public List<String> ensureDailyPartitions(LocalDate fromDayInclusive, LocalDate toDayInclusive) {
    Objects.requireNonNull(fromDayInclusive, "fromDayInclusive must not be null");
    Objects.requireNonNull(toDayInclusive, "toDayInclusive must not be null");
    if (toDayInclusive.isBefore(fromDayInclusive)) {
      throw new IllegalArgumentException("toDayInclusive must not precede fromDayInclusive");
    }

    List<String> ensured = new ArrayList<>();
    for (LocalDate day = fromDayInclusive; !day.isAfter(toDayInclusive); day = day.plusDays(1)) {
      String partitionName =
          jdbcTemplate.queryForObject(
              "SELECT ensure_position_report_partition(?)", String.class, Date.valueOf(day));
      ensured.add(partitionName);
    }
    return List.copyOf(ensured);
  }

  /**
   * Drops all daily partitions whose entire UTC day is strictly older than {@code now - retention}.
   * Rejects any retention shorter than 48 hours ({@code HT-TRL-01}).
   */
  public PartitionExpiryResult dropExpiredPartitions(Instant now, Duration retention) {
    Objects.requireNonNull(now, "now must not be null");
    validateRetention(retention);
    int retentionHours = Math.toIntExact(retention.toHours());

    long startNanos = System.nanoTime();
    List<String> dropped =
        jdbcTemplate.queryForList(
            "SELECT unnest(drop_expired_position_report_partitions(?, ?))",
            String.class,
            retentionHours,
            Timestamp.from(now));
    long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);

    if (!dropped.isEmpty()) {
      log.info(
          "Dropped {} expired position_report partition(s) in {} ms (retention={}h): {}",
          dropped.size(),
          elapsedMs,
          retentionHours,
          dropped);
    }
    return new PartitionExpiryResult(List.copyOf(dropped), elapsedMs);
  }

  /** Convenience maintenance pass: ensures today..today+lookahead and drops expired partitions. */
  public PartitionExpiryResult maintainAt(Instant now) {
    LocalDate todayUtc = now.atOffset(ZoneOffset.UTC).toLocalDate();
    ensureDailyPartitions(todayUtc, todayUtc.plusDays(lookaheadDays));
    return dropExpiredPartitions(now, configuredRetention);
  }

  /** Lists all existing daily {@code position_report_YYYY_MM_DD} partitions sorted ascending. */
  public List<String> listDailyPartitions() {
    return jdbcTemplate.queryForList(
        """
        SELECT c.relname
        FROM pg_inherits i
        JOIN pg_class c ON c.oid = i.inhrelid
        JOIN pg_class p ON p.oid = i.inhparent
        JOIN pg_namespace n ON n.oid = c.relnamespace
        WHERE n.nspname = current_schema()
          AND p.relname = 'position_report'
          AND c.relname ~ '^position_report_[0-9]{4}_[0-9]{2}_[0-9]{2}$'
        ORDER BY c.relname
        """,
        String.class);
  }

  public record PartitionExpiryResult(List<String> droppedPartitions, long elapsedMs) {}
}
