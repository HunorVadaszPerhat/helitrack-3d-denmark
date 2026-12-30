package dk.helitrack.adapter.out.messaging;

import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.stereotype.Component;

/**
 * Micrometer-backed telemetry for Kafka consumer lag and per-hop event age across the HeliTrack
 * surveillance pipeline (Sub-Task 2.1.5).
 *
 * <p>Records event age ({@code now - timeOfApplicability}) at every pipeline hop ({@code ingest},
 * {@code kafka_consume}, {@code postgis_persist}) and tracks per-partition consumer lag. Raises a
 * dashboard warning whenever any hop's event age p95 exceeds {@value #WARNING_THRESHOLD_MS} ms
 * (2 s).
 */
@Component
public class EventPipelineMetrics {

  /** Warning threshold for event age p95 in milliseconds (Sub-Task 2.1.5 Done-when: 2 s). */
  public static final double WARNING_THRESHOLD_MS = 2_000.0;

  public static final String HOP_INGEST = "ingest";
  public static final String HOP_KAFKA_CONSUME = "kafka_consume";
  public static final String HOP_POSTGIS_PERSIST = "postgis_persist";

  public static final String METRIC_EVENT_AGE_MS = "helitrack.event.age.ms";
  public static final String METRIC_CONSUMER_LAG = "helitrack.kafka.consumer.lag";
  public static final String METRIC_CONSUMER_LAG_TOTAL = "helitrack.kafka.consumer.lag.total";

  private static final int WINDOW_CAPACITY = 512;

  private final MeterRegistry meterRegistry;
  private final Map<String, HopTracker> hopTrackers = new ConcurrentHashMap<>();
  private final Map<PartitionKey, AtomicLong> partitionLags = new ConcurrentHashMap<>();
  private final AtomicLong totalLag = new AtomicLong(0L);

  public EventPipelineMetrics(MeterRegistry meterRegistry) {
    this.meterRegistry = Objects.requireNonNull(meterRegistry, "meterRegistry must not be null");
    Gauge.builder(METRIC_CONSUMER_LAG_TOTAL, totalLag, AtomicLong::doubleValue)
        .description("Total Kafka consumer record lag across all assigned surveillance partitions")
        .register(meterRegistry);

    // Pre-register the three canonical hops so dashboards always display every stage.
    trackerFor(HOP_INGEST);
    trackerFor(HOP_KAFKA_CONSUME);
    trackerFor(HOP_POSTGIS_PERSIST);
  }

  /** Records one event-age observation at {@code hop}, clamping negative clock skew to 0 ms. */
  public void recordEventAge(String hop, Duration eventAge) {
    Objects.requireNonNull(hop, "hop must not be null");
    Objects.requireNonNull(eventAge, "eventAge must not be null");
    double ms = Math.max(0.0, eventAge.toNanos() / 1_000_000.0);
    trackerFor(hop).record(ms);
  }

  /** Updates the latest observed consumer lag (in records) for one topic-partition. */
  public void recordPartitionLag(String topic, int partition, long lagRecords) {
    Objects.requireNonNull(topic, "topic must not be null");
    long clamped = Math.max(0L, lagRecords);
    PartitionKey key = new PartitionKey(topic, partition);
    AtomicLong gaugeValue =
        partitionLags.computeIfAbsent(
            key,
            k -> {
              AtomicLong ref = new AtomicLong(0L);
              Gauge.builder(METRIC_CONSUMER_LAG, ref, AtomicLong::doubleValue)
                  .tag("topic", k.topic())
                  .tag("partition", Integer.toString(k.partition()))
                  .description("Kafka consumer record lag for a single topic-partition")
                  .register(meterRegistry);
              return ref;
            });
    gaugeValue.set(clamped);
    recomputeTotalLag();
  }

  /** Produces a point-in-time snapshot for the operator dashboard and warning evaluation. */
  public PipelineMetricsSnapshot snapshot(Instant evaluatedAt) {
    Objects.requireNonNull(evaluatedAt, "evaluatedAt must not be null");

    List<String> hopOrder = List.of(HOP_INGEST, HOP_KAFKA_CONSUME, HOP_POSTGIS_PERSIST);
    List<HopLatencySnapshot> hops = new ArrayList<>();
    for (String hop : hopOrder) {
      HopTracker tracker = hopTrackers.get(hop);
      if (tracker != null) {
        hops.add(tracker.snapshot());
      }
    }
    for (Map.Entry<String, HopTracker> entry : hopTrackers.entrySet()) {
      if (!hopOrder.contains(entry.getKey())) {
        hops.add(entry.getValue().snapshot());
      }
    }

    List<PartitionLagSnapshot> lags =
        partitionLags.entrySet().stream()
            .sorted(
                Comparator.comparing((Map.Entry<PartitionKey, AtomicLong> e) -> e.getKey().topic())
                    .thenComparingInt(e -> e.getKey().partition()))
            .map(
                e ->
                    new PartitionLagSnapshot(
                        e.getKey().topic(), e.getKey().partition(), e.getValue().get()))
            .toList();

    HopLatencySnapshot worstBreach =
        hops.stream()
            .filter(HopLatencySnapshot::exceedsWarningThreshold)
            .max(Comparator.comparingDouble(HopLatencySnapshot::p95Ms))
            .orElse(null);

    boolean warningActive = worstBreach != null;
    String warningReason =
        warningActive
            ? String.format(
                "Event age p95 (%.0f ms) on hop '%s' exceeds %.0f ms warning threshold",
                worstBreach.p95Ms(), worstBreach.hop(), WARNING_THRESHOLD_MS)
            : null;

    return new PipelineMetricsSnapshot(
        WARNING_THRESHOLD_MS,
        warningActive,
        warningReason,
        totalLag.get(),
        lags,
        hops,
        evaluatedAt);
  }

  private HopTracker trackerFor(String hop) {
    return hopTrackers.computeIfAbsent(
        hop,
        h -> {
          DistributionSummary summary =
              DistributionSummary.builder(METRIC_EVENT_AGE_MS)
                  .baseUnit("ms")
                  .tag("hop", h)
                  .publishPercentiles(0.5, 0.95, 0.99)
                  .description("Event age (now - timeOfApplicability) in ms at pipeline hop")
                  .register(meterRegistry);
          return new HopTracker(h, summary);
        });
  }

  private void recomputeTotalLag() {
    long sum = 0L;
    for (AtomicLong lag : partitionLags.values()) {
      sum += lag.get();
    }
    totalLag.set(sum);
  }

  private record PartitionKey(String topic, int partition) {}

  private static final class HopTracker {
    private final String hop;
    private final DistributionSummary summary;
    private final Deque<Double> window = new ArrayDeque<>(WINDOW_CAPACITY);

    HopTracker(String hop, DistributionSummary summary) {
      this.hop = hop;
      this.summary = summary;
    }

    synchronized void record(double ms) {
      summary.record(ms);
      if (window.size() >= WINDOW_CAPACITY) {
        window.removeFirst();
      }
      window.addLast(ms);
    }

    synchronized HopLatencySnapshot snapshot() {
      int n = window.size();
      if (n == 0) {
        return new HopLatencySnapshot(hop, 0, 0.0, 0.0, 0.0, 0.0, false);
      }
      double[] sorted = new double[n];
      int idx = 0;
      for (Double v : window) {
        sorted[idx++] = v;
      }
      Arrays.sort(sorted);
      double p50 = percentile(sorted, 0.50);
      double p95 = percentile(sorted, 0.95);
      double p99 = percentile(sorted, 0.99);
      double max = sorted[n - 1];
      return new HopLatencySnapshot(hop, n, p50, p95, p99, max, p95 > WARNING_THRESHOLD_MS);
    }

    private static double percentile(double[] sorted, double p) {
      int rank = (int) Math.ceil(p * sorted.length) - 1;
      int clamped = Math.max(0, Math.min(rank, sorted.length - 1));
      return sorted[clamped];
    }
  }

  public record HopLatencySnapshot(
      String hop,
      int sampleCount,
      double p50Ms,
      double p95Ms,
      double p99Ms,
      double maxMs,
      boolean exceedsWarningThreshold) {}

  public record PartitionLagSnapshot(String topic, int partition, long lagRecords) {}

  public record PipelineMetricsSnapshot(
      double warningThresholdMs,
      boolean warningActive,
      String warningReason,
      long totalConsumerLag,
      List<PartitionLagSnapshot> partitionLag,
      List<HopLatencySnapshot> hops,
      Instant evaluatedAt) {}
}
