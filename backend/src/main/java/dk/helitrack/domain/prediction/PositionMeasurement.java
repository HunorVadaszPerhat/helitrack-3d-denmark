package dk.helitrack.domain.prediction;

import java.time.Instant;
import java.util.Objects;

/**
 * Single surveillance position observation fed into {@link KalmanTrackFilter} (Sub-Task 2.7.2).
 */
public record PositionMeasurement(
    double latitudeDegrees,
    double longitudeDegrees,
    double altitudeMslMetres,
    Double groundSpeedMps,
    Double trackDegrees,
    MeasurementNoise noise,
    Instant timestamp) {

  public PositionMeasurement {
    if (!Double.isFinite(latitudeDegrees) || latitudeDegrees < -90.0 || latitudeDegrees > 90.0) {
      throw new IllegalArgumentException("latitudeDegrees out of range: " + latitudeDegrees);
    }
    if (!Double.isFinite(longitudeDegrees)
        || longitudeDegrees < -180.0
        || longitudeDegrees > 180.0) {
      throw new IllegalArgumentException("longitudeDegrees out of range: " + longitudeDegrees);
    }
    if (!Double.isFinite(altitudeMslMetres)) {
      throw new IllegalArgumentException("altitudeMslMetres must be finite");
    }
    if (groundSpeedMps != null && (!Double.isFinite(groundSpeedMps) || groundSpeedMps < 0.0)) {
      throw new IllegalArgumentException("groundSpeedMps must be finite and >= 0");
    }
    if (trackDegrees != null && !Double.isFinite(trackDegrees)) {
      throw new IllegalArgumentException("trackDegrees must be finite");
    }
    Objects.requireNonNull(noise, "noise must not be null");
    Objects.requireNonNull(timestamp, "timestamp must not be null");
  }
}
