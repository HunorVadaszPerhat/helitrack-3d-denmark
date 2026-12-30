package dk.helitrack.adapter.in.web;

import dk.helitrack.adapter.out.messaging.EventPipelineMetrics;
import dk.helitrack.adapter.out.messaging.EventPipelineMetrics.PipelineMetricsSnapshot;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Operator diagnostics endpoint exposing Kafka consumer lag and per-hop event age (p50/p95/p99/max)
 * together with the 2 s event-age p95 warning state (Sub-Task 2.1.5).
 */
@RestController
@RequestMapping("/api/v1/diagnostics/pipeline-metrics")
public class PipelineMetricsController {

  private final EventPipelineMetrics metrics;
  private final Clock clock;

  public PipelineMetricsController(EventPipelineMetrics metrics) {
    this.metrics = Objects.requireNonNull(metrics, "metrics must not be null");
    this.clock = Clock.systemUTC();
  }

  @GetMapping
  public PipelineMetricsSnapshot current() {
    return metrics.snapshot(Instant.now(clock));
  }
}
