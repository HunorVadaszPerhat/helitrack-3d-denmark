package dk.helitrack.domain.prediction;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Read-only operational view of an active managed track at a point in time, explicitly marking
 * {@code predicted = true} whenever the track is coasting (Sub-Task 2.7.3; {@code HT-PRD-01}).
 */
public record ManagedTrackSnapshot(
    String icao24,
    TrackLifecyclePhase phase,
    KalmanTrackState state,
    UncertaintyEllipse uncertaintyEllipse,
    Instant lastReportedAt,
    Duration timeSinceLastReport,
    boolean predicted) {

  public ManagedTrackSnapshot {
    if (icao24 == null || icao24.isBlank()) {
      throw new IllegalArgumentException("icao24 must not be blank");
    }
    Objects.requireNonNull(phase, "phase must not be null");
    Objects.requireNonNull(state, "state must not be null");
    Objects.requireNonNull(uncertaintyEllipse, "uncertaintyEllipse must not be null");
    Objects.requireNonNull(lastReportedAt, "lastReportedAt must not be null");
    Objects.requireNonNull(timeSinceLastReport, "timeSinceLastReport must not be null");
  }
}
