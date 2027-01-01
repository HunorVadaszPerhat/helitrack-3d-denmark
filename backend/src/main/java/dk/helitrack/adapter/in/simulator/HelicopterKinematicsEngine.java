package dk.helitrack.adapter.in.simulator;

import dk.helitrack.domain.model.AltitudeUnit;
import dk.helitrack.domain.model.GeometricAltitude;
import dk.helitrack.domain.model.GroundSpeed;
import dk.helitrack.domain.model.SpeedUnit;
import dk.helitrack.domain.model.TrueTrack;
import dk.helitrack.domain.model.Wgs84Position;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Pure, deterministic fixed-step helicopter flight kinematics engine (Sub-Task 1.4.1).
 *
 * <p>Propagates a {@link HelicopterKinematicState} forward by a fixed {@link Duration} step while
 * enforcing {@link HelicopterPerformanceProfile} limits for airspeed, acceleration, climb/descent
 * rate, turn rate, altitude ceiling, aviation wind drift, and earth-fixed hover station-keeping.
 * Uses second-order midpoint heading integration on the WGS-84 ellipsoid so standard rate-one turns
 * trace accurate circular arcs without numerical spiral drift.
 */
public final class HelicopterKinematicsEngine {

  /** Maximum allowed fixed step size to preserve second-order turn integration accuracy. */
  public static final Duration MAX_STEP_DURATION = Duration.ofSeconds(2);

  private static final double STATIONARY_SPEED_THRESHOLD_KNOTS = 0.01;
  private static final double ALTITUDE_SNAP_FEET = 0.05;
  private static final double VERTICAL_SPEED_SNAP_FPM = 5.0;

  /**
   * Advances {@code state} by exactly {@code stepDuration} under {@code command} and {@code wind}.
   */
  public HelicopterKinematicState step(
      HelicopterKinematicState state,
      HelicopterPerformanceProfile profile,
      FlightCommand command,
      WindVector wind,
      Duration stepDuration) {
    Objects.requireNonNull(state, "state must not be null");
    Objects.requireNonNull(profile, "profile must not be null");
    Objects.requireNonNull(command, "command must not be null");
    Objects.requireNonNull(wind, "wind must not be null");
    Objects.requireNonNull(stepDuration, "stepDuration must not be null");

    if (stepDuration.isZero()
        || stepDuration.isNegative()
        || stepDuration.compareTo(MAX_STEP_DURATION) > 0) {
      throw new IllegalArgumentException(
          "Fixed stepDuration must be in (0, " + MAX_STEP_DURATION + "], got: " + stepDuration);
    }

    double dt = stepDuration.toNanos() / 1_000_000_000.0;
    Instant nextTime = state.time().plus(stepDuration);

    // 1. Heading & turn-rate update (bounded by profile.maxTurnRateDegPerSec).
    double deltaHeadingDeg = computeDeltaHeadingDegrees(state.headingDegrees(), profile, command, dt);
    double turnRateDegPerSec = deltaHeadingDeg / dt;
    double midHeadingDeg =
        Wgs84Geodesy.normalizeDegrees360(state.headingDegrees() + 0.5 * deltaHeadingDeg);
    double nextHeadingDeg =
        Wgs84Geodesy.normalizeDegrees360(state.headingDegrees() + deltaHeadingDeg);

    // 2. Vertical climb/descent profile update (bounded by climb/descent and vertical accel limits).
    VerticalResult vertical = computeVerticalStep(state, profile, command, dt);

    // 3. Horizontal motion: either earth-fixed hover hold or forward flight with wind drift.
    if (command.hoverHold()) {
      return stepHoverHold(
          state,
          profile,
          wind,
          dt,
          nextTime,
          nextHeadingDeg,
          turnRateDegPerSec,
          vertical);
    }
    return stepForwardFlight(
        state,
        profile,
        command,
        wind,
        dt,
        nextTime,
        midHeadingDeg,
        nextHeadingDeg,
        turnRateDegPerSec,
        vertical);
  }

  private HelicopterKinematicState stepForwardFlight(
      HelicopterKinematicState state,
      HelicopterPerformanceProfile profile,
      FlightCommand command,
      WindVector wind,
      double dt,
      Instant nextTime,
      double midHeadingDeg,
      double nextHeadingDeg,
      double turnRateDegPerSec,
      VerticalResult vertical) {
    double targetTasKnots = Math.min(command.targetAirspeedKnots(), profile.maxAirspeedKnots());
    double currentTasKnots = state.trueAirspeedKnots();
    double tasDelta = targetTasKnots - currentTasKnots;
    double maxTasChange =
        (tasDelta >= 0.0
                ? profile.maxAccelerationKnotsPerSec()
                : profile.maxDecelerationKnotsPerSec())
            * dt;
    double nextTasKnots = currentTasKnots + clamp(tasDelta, -maxTasChange, maxTasChange);
    nextTasKnots = clamp(nextTasKnots, 0.0, profile.maxAirspeedKnots());

    // Midpoint ground velocity = midpoint airspeed vector + meteorological wind drift vector.
    double midTasMs = SpeedUnit.KNOTS.toMetresPerSecond(0.5 * (currentTasKnots + nextTasKnots));
    double midHeadingRad = Math.toRadians(midHeadingDeg);
    double windNorthMs = wind.driftNorthMetersPerSecond();
    double windEastMs = wind.driftEastMetersPerSecond();

    double midGroundNorthMs = midTasMs * Math.cos(midHeadingRad) + windNorthMs;
    double midGroundEastMs = midTasMs * Math.sin(midHeadingRad) + windEastMs;

    Wgs84Position nextPosition =
        Wgs84Geodesy.displace(state.position(), midGroundNorthMs * dt, midGroundEastMs * dt);

    // End-of-step ground speed and true track (distinct from nose heading whenever wind is non-zero).
    double endTasMs = SpeedUnit.KNOTS.toMetresPerSecond(nextTasKnots);
    double endHeadingRad = Math.toRadians(nextHeadingDeg);
    double endGroundNorthMs = endTasMs * Math.cos(endHeadingRad) + windNorthMs;
    double endGroundEastMs = endTasMs * Math.sin(endHeadingRad) + windEastMs;

    double endGroundSpeedKnots =
        SpeedUnit.METRES_PER_SECOND.toKnots(Math.hypot(endGroundNorthMs, endGroundEastMs));
    TrueTrack endTrack = computeTrueTrack(endGroundNorthMs, endGroundEastMs, endGroundSpeedKnots);

    boolean onGround =
        vertical.altitudeFeet() <= profile.minAltitudeFeet() + ALTITUDE_SNAP_FEET
            && endGroundSpeedKnots < 0.5
            && Math.abs(vertical.verticalSpeedFpm()) < VERTICAL_SPEED_SNAP_FPM;

    return new HelicopterKinematicState(
        nextTime,
        nextPosition,
        GeometricAltitude.aboveMeanSeaLevel(vertical.altitudeFeet(), AltitudeUnit.FEET),
        nextHeadingDeg,
        nextTasKnots,
        GroundSpeed.of(endGroundSpeedKnots, SpeedUnit.KNOTS),
        endTrack,
        vertical.verticalSpeedFpm(),
        turnRateDegPerSec,
        false,
        onGround);
  }

  private HelicopterKinematicState stepHoverHold(
      HelicopterKinematicState state,
      HelicopterPerformanceProfile profile,
      WindVector wind,
      double dt,
      Instant nextTime,
      double nextHeadingDeg,
      double turnRateDegPerSec,
      VerticalResult vertical) {
    // Decelerate smoothly to 0 kt ground speed, then lock horizontal station against the wind.
    double currentGsKnots = state.groundSpeed().inKnots();
    double maxDecel = profile.maxDecelerationKnotsPerSec() * dt;
    double nextGsKnots = Math.max(0.0, currentGsKnots - maxDecel);

    Wgs84Position nextPosition = state.position();
    TrueTrack nextTrack = null;
    double nextTasKnots;

    if (currentGsKnots > STATIONARY_SPEED_THRESHOLD_KNOTS) {
      double trackDeg =
          state.trueTrack() != null ? state.trueTrack().inDegrees() : state.headingDegrees();
      double midGsMs = SpeedUnit.KNOTS.toMetresPerSecond(0.5 * (currentGsKnots + nextGsKnots));
      double trackRad = Math.toRadians(trackDeg);
      nextPosition =
          Wgs84Geodesy.displace(
              state.position(), midGsMs * Math.cos(trackRad) * dt, midGsMs * Math.sin(trackRad) * dt);
      if (nextGsKnots > STATIONARY_SPEED_THRESHOLD_KNOTS) {
        nextTrack = TrueTrack.ofDegrees(trackDeg);
      }
    }

    if (nextGsKnots <= STATIONARY_SPEED_THRESHOLD_KNOTS) {
      nextGsKnots = 0.0;
      nextTrack = null;
      // Holding station over ground in wind requires airspeed equal and opposite to the wind.
      nextTasKnots = Math.min(wind.speedKnots(), profile.maxAirspeedKnots());
    } else {
      double trackRad = Math.toRadians(nextTrack.inDegrees());
      double gsMs = SpeedUnit.KNOTS.toMetresPerSecond(nextGsKnots);
      double airNorthMs = gsMs * Math.cos(trackRad) - wind.driftNorthMetersPerSecond();
      double airEastMs = gsMs * Math.sin(trackRad) - wind.driftEastMetersPerSecond();
      nextTasKnots =
          Math.min(
              SpeedUnit.METRES_PER_SECOND.toKnots(Math.hypot(airNorthMs, airEastMs)),
              profile.maxAirspeedKnots());
    }

    boolean onGround =
        vertical.altitudeFeet() <= profile.minAltitudeFeet() + ALTITUDE_SNAP_FEET
            && nextGsKnots == 0.0
            && Math.abs(vertical.verticalSpeedFpm()) < VERTICAL_SPEED_SNAP_FPM;
    boolean hovering = !onGround && nextGsKnots == 0.0;

    return new HelicopterKinematicState(
        nextTime,
        nextPosition,
        GeometricAltitude.aboveMeanSeaLevel(vertical.altitudeFeet(), AltitudeUnit.FEET),
        nextHeadingDeg,
        nextTasKnots,
        GroundSpeed.of(nextGsKnots, SpeedUnit.KNOTS),
        nextTrack,
        vertical.verticalSpeedFpm(),
        turnRateDegPerSec,
        hovering,
        onGround);
  }

  private static double computeDeltaHeadingDegrees(
      double currentHeadingDeg,
      HelicopterPerformanceProfile profile,
      FlightCommand command,
      double dt) {
    double maxTurnRate = profile.maxTurnRateDegPerSec();
    if (command.commandedTurnRateDegPerSec() != null) {
      double clampedRate = clamp(command.commandedTurnRateDegPerSec(), -maxTurnRate, maxTurnRate);
      return clampedRate * dt;
    }
    if (command.targetHeadingDegrees() != null) {
      double error =
          Wgs84Geodesy.shortestTurnDegrees(currentHeadingDeg, command.targetHeadingDegrees());
      double maxStepDeg = maxTurnRate * dt;
      return clamp(error, -maxStepDeg, maxStepDeg);
    }
    return 0.0;
  }

  private static VerticalResult computeVerticalStep(
      HelicopterKinematicState state,
      HelicopterPerformanceProfile profile,
      FlightCommand command,
      double dt) {
    double targetAlt =
        clamp(command.targetAltitudeFeet(), profile.minAltitudeFeet(), profile.serviceCeilingFeet());
    double currentAlt = state.altitudeMsl().inFeet();
    double currentVs = state.verticalSpeedFpm();
    double altError = targetAlt - currentAlt;

    if (Math.abs(altError) <= ALTITUDE_SNAP_FEET && Math.abs(currentVs) <= VERTICAL_SPEED_SNAP_FPM) {
      return new VerticalResult(targetAlt, 0.0);
    }

    // Smooth braking profile: v_capture = sqrt(120 * a_fpm_per_s * |altError_ft|).
    double maxDescentFpm =
        command.maxDescentFeetPerMinute() == null
            ? profile.maxDescentRateFpm()
            : Math.min(profile.maxDescentRateFpm(), command.maxDescentFeetPerMinute());
    double maxRateForDirection = altError >= 0.0 ? profile.maxClimbRateFpm() : maxDescentFpm;
    double brakingSpeedFpm =
        Math.sqrt(120.0 * profile.maxVerticalAccelFpmPerSec() * Math.abs(altError));
    double oneStepSpeedFpm = Math.abs(altError) * 60.0 / dt;
    double desiredMagnitude =
        Math.min(maxRateForDirection, Math.min(brakingSpeedFpm, oneStepSpeedFpm));
    double desiredVs = Math.copySign(desiredMagnitude, altError);

    double maxVsDelta = profile.maxVerticalAccelFpmPerSec() * dt;
    double nextVs = currentVs + clamp(desiredVs - currentVs, -maxVsDelta, maxVsDelta);
    nextVs = clamp(nextVs, -profile.maxDescentRateFpm(), profile.maxClimbRateFpm());

    double midVs = 0.5 * (currentVs + nextVs);
    double nextAlt = currentAlt + (midVs / 60.0) * dt;

    // Prevent micro-overshoot across target altitude during final capture step.
    if ((altError > 0.0 && nextAlt >= targetAlt) || (altError < 0.0 && nextAlt <= targetAlt)) {
      nextAlt = targetAlt;
      nextVs = 0.0;
    }

    nextAlt = clamp(nextAlt, profile.minAltitudeFeet(), profile.serviceCeilingFeet());
    return new VerticalResult(nextAlt, nextVs);
  }

  private static TrueTrack computeTrueTrack(
      double groundNorthMs, double groundEastMs, double groundSpeedKnots) {
    if (groundSpeedKnots <= STATIONARY_SPEED_THRESHOLD_KNOTS) {
      return null;
    }
    double degrees = Wgs84Geodesy.normalizeDegrees360(Math.toDegrees(Math.atan2(groundEastMs, groundNorthMs)));
    return TrueTrack.ofDegrees(degrees);
  }

  private static double clamp(double value, double min, double max) {
    return Math.max(min, Math.min(max, value));
  }

  private record VerticalResult(double altitudeFeet, double verticalSpeedFpm) {}
}
