package dk.helitrack.domain.prediction;

import java.time.Instant;
import java.util.Objects;

/**
 * Extrapolated future aircraft position explicitly tagged as {@code predicted = true} (Sub-Task
 * 2.7.1; {@code HT-PRD-01}).
 */
public record PredictedPosition(
    double latitudeDegrees,
    double longitudeDegrees,
    double altitudeMslMetres,
    double predictedTrackDegrees,
    double horizonSeconds,
    Instant predictedAt,
    MotionModel model,
    boolean predicted) {

  public PredictedPosition {
    if (!Double.isFinite(latitudeDegrees) || latitudeDegrees < -90.0 || latitudeDegrees > 90.0) {
      throw new IllegalArgumentException("latitudeDegrees out of range");
    }
    if (!Double.isFinite(longitudeDegrees)
        || longitudeDegrees < -180.0
        || longitudeDegrees > 180.0) {
      throw new IllegalArgumentException("longitudeDegrees out of range");
    }
    if (!Double.isFinite(altitudeMslMetres)) {
      throw new IllegalArgumentException("altitudeMslMetres must be finite");
    }
    if (!Double.isFinite(horizonSeconds) || horizonSeconds < 0.0) {
      throw new IllegalArgumentException("horizonSeconds must be finite and >= 0");
    }
    predictedTrackDegrees = Wgs84Ellipsoid.normalizeBearing(predictedTrackDegrees);
    Objects.requireNonNull(predictedAt, "predictedAt must not be null");
    Objects.requireNonNull(model, "model must not be null");
  }
}
