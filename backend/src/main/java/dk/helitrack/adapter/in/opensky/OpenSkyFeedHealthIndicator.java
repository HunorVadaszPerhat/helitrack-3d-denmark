package dk.helitrack.adapter.in.opensky;

import java.util.Objects;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;

/**
 * Spring Boot 4.2 Actuator {@link HealthIndicator} exposing live OpenSky feed health under {@code
 * /actuator/health} (Sub-Task 1.3.5).
 *
 * <p>Uses custom operational statuses ({@code DEGRADED}, {@code STALE}) rather than {@code DOWN} so
 * an external internet feed outage is visibly reported to operators without tripping Kubernetes
 * liveness/readiness restarts.
 */
public class OpenSkyFeedHealthIndicator implements HealthIndicator {

  private final OpenSkyFeedHealthMonitor monitor;

  public OpenSkyFeedHealthIndicator(OpenSkyFeedHealthMonitor monitor) {
    this.monitor = Objects.requireNonNull(monitor, "monitor must not be null");
  }

  @Override
  public Health health() {
    FeedHealthSnapshot snap = monitor.snapshot();
    Health.Builder builder =
        switch (snap.state()) {
          case HEALTHY, IDLE -> Health.up();
          case DEGRADED -> Health.status("DEGRADED");
          case STALE -> Health.status("STALE");
        };

    builder
        .withDetail("feedId", snap.feedId())
        .withDetail("state", snap.state().name())
        .withDetail("consecutiveFailures", snap.consecutiveFailures())
        .withDetail("totalSuccesses", snap.totalSuccesses())
        .withDetail("totalFailures", snap.totalFailures());

    if (snap.lastSuccessAt() != null) {
      builder.withDetail("lastSuccessAt", snap.lastSuccessAt().toString());
    }
    if (snap.secondsSinceLastSuccess() != null) {
      builder.withDetail("secondsSinceLastSuccess", snap.secondsSinceLastSuccess());
    }
    if (snap.lastFailureAt() != null) {
      builder.withDetail("lastFailureAt", snap.lastFailureAt().toString());
    }
    if (snap.lastError() != null) {
      builder.withDetail("lastError", snap.lastError());
    }
    return builder.build();
  }
}
