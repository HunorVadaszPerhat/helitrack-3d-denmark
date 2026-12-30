package dk.helitrack.domain.prediction;

import java.time.Instant;
import java.util.Objects;

/**
 * Immutable snapshot of the 6-state Kalman filter estimate (position, velocity, and 1-sigma
 * uncertainty in {@code EPSG:25832} metres and WGS-84 degrees; Sub-Task 2.7.2).
 */
public record KalmanTrackState(
    double latitudeDegrees,
    double longitudeDegrees,
    double altitudeMslMetres,
    double eastingMetres,
    double northingMetres,
    double vxMps,
    double vyMps,
    double vzMps,
    double sigmaEastMetres,
    double sigmaNorthMetres,
    double sigmaAltMetres,
    Instant timestamp,
    int acceptedUpdates,
    int rejectedOutliers) {

  public KalmanTrackState {
    Objects.requireNonNull(timestamp, "timestamp must not be null");
  }

  /** Estimated horizontal ground speed in m/s. */
  public double groundSpeedMps() {
    return Math.hypot(vxMps, vyMps);
  }

  /** Estimated true track in degrees {@code [0, 360)} clockwise from North. */
  public double trackDegrees() {
    if (groundSpeedMps() < 1e-6) {
      return 0.0;
    }
    return Wgs84Ellipsoid.normalizeBearing(Math.toDegrees(Math.atan2(vxMps, vyMps)));
  }

  /** Converts this filtered state into a {@link KinematicState} for dead-reckoning extrapolation. */
  public KinematicState toKinematicState(double turnRateDegPerSec) {
    return new KinematicState(
        latitudeDegrees,
        longitudeDegrees,
        altitudeMslMetres,
        groundSpeedMps(),
        trackDegrees(),
        vzMps,
        turnRateDegPerSec,
        timestamp);
  }
}
