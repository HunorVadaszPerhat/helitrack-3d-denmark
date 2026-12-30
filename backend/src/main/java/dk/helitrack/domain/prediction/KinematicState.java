package dk.helitrack.domain.prediction;

import java.time.Instant;
import java.util.Objects;

/**
 * Instantaneous aircraft kinematic state on the WGS-84 ellipsoid used as input to dead reckoning
 * and track prediction (Sub-Task 2.7.1).
 */
public record KinematicState(
    double latitudeDegrees,
    double longitudeDegrees,
    double altitudeMslMetres,
    double groundSpeedMps,
    double trackDegrees,
    double verticalRateMps,
    double turnRateDegPerSec,
    Instant timestamp) {

  public static final double KNOTS_TO_MPS = 1852.0 / 3600.0;

  public KinematicState {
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
    if (!Double.isFinite(groundSpeedMps) || groundSpeedMps < 0.0) {
      throw new IllegalArgumentException("groundSpeedMps must be finite and >= 0");
    }
    if (!Double.isFinite(trackDegrees)) {
      throw new IllegalArgumentException("trackDegrees must be finite");
    }
    trackDegrees = Wgs84Ellipsoid.normalizeBearing(trackDegrees);
    if (!Double.isFinite(verticalRateMps)) {
      throw new IllegalArgumentException("verticalRateMps must be finite");
    }
    if (!Double.isFinite(turnRateDegPerSec)) {
      throw new IllegalArgumentException("turnRateDegPerSec must be finite");
    }
    Objects.requireNonNull(timestamp, "timestamp must not be null");
  }
}
