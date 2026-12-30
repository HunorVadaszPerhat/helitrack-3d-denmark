package dk.helitrack.domain.prediction;

import java.time.Instant;
import java.util.Objects;

/**
 * State-transition event emitted whenever a track changes {@link TrackLifecyclePhase} (Sub-Task
 * 2.7.3).
 */
public record TrackLifecycleEvent(
    String icao24,
    TrackLifecyclePhase previousPhase,
    TrackLifecyclePhase newPhase,
    Instant occurredAt,
    KalmanTrackState state,
    UncertaintyEllipse uncertaintyEllipse,
    String reason) {

  public TrackLifecycleEvent {
    if (icao24 == null || icao24.isBlank()) {
      throw new IllegalArgumentException("icao24 must not be blank");
    }
    Objects.requireNonNull(newPhase, "newPhase must not be null");
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
    Objects.requireNonNull(state, "state must not be null");
    Objects.requireNonNull(uncertaintyEllipse, "uncertaintyEllipse must not be null");
    if (reason == null || reason.isBlank()) {
      throw new IllegalArgumentException("reason must not be blank");
    }
  }
}
