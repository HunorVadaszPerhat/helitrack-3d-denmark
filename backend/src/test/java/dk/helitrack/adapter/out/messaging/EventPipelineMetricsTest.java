package dk.helitrack.adapter.out.messaging;

import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.adapter.out.messaging.EventPipelineMetrics.HopLatencySnapshot;
import dk.helitrack.adapter.out.messaging.EventPipelineMetrics.PipelineMetricsSnapshot;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Verifies Sub-Task 2.1.5: Micrometer metrics for per-partition consumer lag and per-hop event age,
 * and warning activation when event age p95 passes 2 s (2,000 ms).
 */
class EventPipelineMetricsTest {

  @Test
  @DisplayName("Tracks per-hop event age and consumer lag in Micrometer with no warning below 2 s")
  void recordsPerHopAgeAndLagBelowWarningThreshold() {
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    EventPipelineMetrics metrics = new EventPipelineMetrics(registry);

    for (int i = 0; i < 20; i++) {
      metrics.recordEventAge(EventPipelineMetrics.HOP_INGEST, Duration.ofMillis(180 + i * 5L));
      metrics.recordEventAge(
          EventPipelineMetrics.HOP_KAFKA_CONSUME, Duration.ofMillis(350 + i * 10L));
      metrics.recordEventAge(
          EventPipelineMetrics.HOP_POSTGIS_PERSIST, Duration.ofMillis(480 + i * 10L));
    }
    metrics.recordPartitionLag(HeliTrackTopics.SURVEILLANCE_RAW, 0, 4L);
    metrics.recordPartitionLag(HeliTrackTopics.SURVEILLANCE_RAW, 1, 7L);

    PipelineMetricsSnapshot snap = metrics.snapshot(Instant.parse("2026-12-30T12:00:00Z"));
    assertThat(snap.warningActive()).isFalse();
    assertThat(snap.warningReason()).isNull();
    assertThat(snap.warningThresholdMs()).isEqualTo(2_000.0);
    assertThat(snap.totalConsumerLag()).isEqualTo(11L);
    assertThat(snap.partitionLag()).hasSize(2);
    assertThat(snap.hops()).hasSize(3);

    // Verify Micrometer meters are registered and populated.
    assertThat(
            registry
                .find(EventPipelineMetrics.METRIC_EVENT_AGE_MS)
                .tag("hop", EventPipelineMetrics.HOP_KAFKA_CONSUME)
                .summary())
        .isNotNull()
        .satisfies(s -> assertThat(s.count()).isEqualTo(20L));
    assertThat(
            registry
                .find(EventPipelineMetrics.METRIC_CONSUMER_LAG_TOTAL)
                .gauge())
        .isNotNull()
        .satisfies(g -> assertThat(g.value()).isEqualTo(11.0));
  }

  @Test
  @DisplayName("Raises warning when event age p95 passes 2 s (2,000 ms) on any hop")
  void raisesWarningWhenEventAgeP95ExceedsTwoSeconds() {
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    EventPipelineMetrics metrics = new EventPipelineMetrics(registry);

    // 18 healthy samples (500 ms) + 2 delayed samples (2,450 ms) => 95th percentile (rank 19/20) = 2,450 ms > 2,000 ms.
    for (int i = 0; i < 18; i++) {
      metrics.recordEventAge(EventPipelineMetrics.HOP_KAFKA_CONSUME, Duration.ofMillis(500));
    }
    metrics.recordEventAge(EventPipelineMetrics.HOP_KAFKA_CONSUME, Duration.ofMillis(2_450));
    metrics.recordEventAge(EventPipelineMetrics.HOP_KAFKA_CONSUME, Duration.ofMillis(2_600));

    PipelineMetricsSnapshot snap = metrics.snapshot(Instant.parse("2026-12-30T12:01:00Z"));
    assertThat(snap.warningActive()).isTrue();
    assertThat(snap.warningReason())
        .contains("kafka_consume")
        .contains("2450 ms")
        .contains("2000 ms");

    HopLatencySnapshot consumeHop =
        snap.hops().stream()
            .filter(h -> h.hop().equals(EventPipelineMetrics.HOP_KAFKA_CONSUME))
            .findFirst()
            .orElseThrow();
    assertThat(consumeHop.p95Ms()).isEqualTo(2_450.0);
    assertThat(consumeHop.exceedsWarningThreshold()).isTrue();
  }
}
