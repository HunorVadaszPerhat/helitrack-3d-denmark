package dk.helitrack.domain.airspace;

import java.time.Instant;
import java.util.Objects;

/**
 * State-change alert event emitted ONLY when an aircraft's geofence state changes (Sub-Task 2.5.4;
 * {@code HT-AIR-01}).
 */
public record AirspaceAlertEvent(
    String icao24,
    String designator,
    AirspaceType airspaceType,
    AirspaceAlertTransition transition,
    Instant reportTime,
    Instant detectedAt,
    long detectionLatencyMillis,
    double horizontalDistanceMetres,
    String cause) {

  public AirspaceAlertEvent {
    if (icao24 == null || icao24.isBlank()) {
      throw new IllegalArgumentException("icao24 must not be blank");
    }
    if (designator == null || designator.isBlank()) {
      throw new IllegalArgumentException("designator must not be blank");
    }
    Objects.requireNonNull(airspaceType, "airspaceType must not be null");
    Objects.requireNonNull(transition, "transition must not be null");
    Objects.requireNonNull(reportTime, "reportTime must not be null");
    Objects.requireNonNull(detectedAt, "detectedAt must not be null");
    if (detectionLatencyMillis < 0) {
      throw new IllegalArgumentException("detectionLatencyMillis must be >= 0");
    }
    if (cause == null || cause.isBlank()) {
      throw new IllegalArgumentException("cause must not be blank");
    }
  }
}
