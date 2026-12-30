package dk.helitrack.domain.prediction;

import java.time.Instant;
import java.util.Objects;

/**
 * Ellipsoidal dead-reckoning predictor implementing both Constant Velocity (CV) and Constant Turn
 * Rate (CTR) motion models on the WGS-84 ellipsoid (Sub-Task 2.7.1).
 *
 * <p>Straight-line (CV) prediction accumulates large lateral errors during turns (40 m at 5 s,
 * 160 m at 10 s, and 1,358 m at 30 s for a 120 kt helicopter in a standard 3°/s rate-one turn).
 * Constant Turn Rate (CTR) integrates the exact circular-arc chord on the WGS-84 ellipsoid, keeping
 * error sub-metre across the full 30 s horizon.
 */
public final class DeadReckoningPredictor {

  private static final double MIN_TURN_RATE_DEG_PER_SEC = 1e-4;

  private DeadReckoningPredictor() {}

  /**
   * Predicts aircraft position {@code horizonSeconds} ahead using Constant Velocity (geodesic
   * straight line on WGS-84).
   */
  public static PredictedPosition predictConstantVelocity(
      KinematicState state, double horizonSeconds) {
    validateInputs(state, horizonSeconds);
    double distanceMetres = state.groundSpeedMps() * horizonSeconds;
    Wgs84Ellipsoid.DirectResult dest =
        Wgs84Ellipsoid.direct(
            state.latitudeDegrees(),
            state.longitudeDegrees(),
            state.trackDegrees(),
            distanceMetres);

    double altMsl = state.altitudeMslMetres() + state.verticalRateMps() * horizonSeconds;
    Instant predictedAt = state.timestamp().plusNanos(Math.round(horizonSeconds * 1_000_000_000.0));
    return new PredictedPosition(
        dest.latitudeDegrees(),
        dest.longitudeDegrees(),
        altMsl,
        dest.finalBearingDegrees(),
        horizonSeconds,
        predictedAt,
        MotionModel.CONSTANT_VELOCITY,
        true);
  }

  /**
   * Predicts aircraft position {@code horizonSeconds} ahead using Constant Turn Rate on the WGS-84
   * ellipsoid. Falls back seamlessly to Constant Velocity when {@code |turnRate| < 1e-4 deg/s}.
   */
  public static PredictedPosition predictConstantTurnRate(
      KinematicState state, double horizonSeconds) {
    validateInputs(state, horizonSeconds);
    if (Math.abs(state.turnRateDegPerSec()) < MIN_TURN_RATE_DEG_PER_SEC
        || state.groundSpeedMps() < 1e-6
        || horizonSeconds == 0.0) {
      PredictedPosition cv = predictConstantVelocity(state, horizonSeconds);
      return new PredictedPosition(
          cv.latitudeDegrees(),
          cv.longitudeDegrees(),
          cv.altitudeMslMetres(),
          cv.predictedTrackDegrees(),
          cv.horizonSeconds(),
          cv.predictedAt(),
          MotionModel.CONSTANT_TURN_RATE,
          true);
    }

    double omegaRadPerSec = Math.toRadians(state.turnRateDegPerSec());
    double deltaPsiRad = omegaRadPerSec * horizonSeconds;
    double turnRadiusMetres = state.groundSpeedMps() / Math.abs(omegaRadPerSec);
    double chordMetres = 2.0 * turnRadiusMetres * Math.sin(Math.abs(deltaPsiRad) / 2.0);
    double chordBearingDeg =
        Wgs84Ellipsoid.normalizeBearing(
            state.trackDegrees() + (state.turnRateDegPerSec() * horizonSeconds) / 2.0);

    Wgs84Ellipsoid.DirectResult dest =
        Wgs84Ellipsoid.direct(
            state.latitudeDegrees(), state.longitudeDegrees(), chordBearingDeg, chordMetres);

    double finalTrackDeg =
        Wgs84Ellipsoid.normalizeBearing(
            state.trackDegrees() + state.turnRateDegPerSec() * horizonSeconds);
    double altMsl = state.altitudeMslMetres() + state.verticalRateMps() * horizonSeconds;
    Instant predictedAt = state.timestamp().plusNanos(Math.round(horizonSeconds * 1_000_000_000.0));

    return new PredictedPosition(
        dest.latitudeDegrees(),
        dest.longitudeDegrees(),
        altMsl,
        finalTrackDeg,
        horizonSeconds,
        predictedAt,
        MotionModel.CONSTANT_TURN_RATE,
        true);
  }

  /**
   * High-resolution (100 Hz) ellipsoidal truth integrator used to benchmark dead-reckoning models
   * against continuous turning/straight flight on the WGS-84 ellipsoid.
   */
  public static Wgs84Ellipsoid.DirectResult integrateEllipsoidalTruth(
      KinematicState state, double horizonSeconds) {
    validateInputs(state, horizonSeconds);
    int steps = Math.max(1, (int) Math.round(horizonSeconds * 100.0));
    double dt = horizonSeconds / steps;
    double lat = state.latitudeDegrees();
    double lon = state.longitudeDegrees();
    double track = state.trackDegrees();
    double stepDist = state.groundSpeedMps() * dt;
    double halfStepTurn = state.turnRateDegPerSec() * dt * 0.5;

    for (int i = 0; i < steps; i++) {
      // Midpoint (RK2) heading on the WGS-84 ellipsoid for each 10 ms step.
      double midTrack = Wgs84Ellipsoid.normalizeBearing(track + halfStepTurn);
      Wgs84Ellipsoid.DirectResult next = Wgs84Ellipsoid.direct(lat, lon, midTrack, stepDist);
      lat = next.latitudeDegrees();
      lon = next.longitudeDegrees();
      track = Wgs84Ellipsoid.normalizeBearing(next.finalBearingDegrees() + halfStepTurn);
    }
    return new Wgs84Ellipsoid.DirectResult(lat, lon, track);
  }

  private static void validateInputs(KinematicState state, double horizonSeconds) {
    Objects.requireNonNull(state, "state must not be null");
    if (!Double.isFinite(horizonSeconds) || horizonSeconds < 0.0) {
      throw new IllegalArgumentException(
          "horizonSeconds must be finite and >= 0: " + horizonSeconds);
    }
  }
}
