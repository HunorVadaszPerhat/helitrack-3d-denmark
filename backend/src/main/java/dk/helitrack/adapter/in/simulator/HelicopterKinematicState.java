package dk.helitrack.adapter.in.simulator;

import dk.helitrack.domain.model.AltitudeUnit;
import dk.helitrack.domain.model.GeometricAltitude;
import dk.helitrack.domain.model.GroundSpeed;
import dk.helitrack.domain.model.SpeedUnit;
import dk.helitrack.domain.model.TrueTrack;
import dk.helitrack.domain.model.Wgs84Position;
import java.time.Instant;
import java.util.Objects;

/**
 * Immutable physical state snapshot of a simulated helicopter at a UTC instant (Sub-Task 1.4.1).
 *
 * <p>Explicitly separates nose {@code headingDegrees} (True) from ground {@code trueTrack} so wind
 * drift is accurately modeled, and carries unit-safe {@link GeometricAltitude} (feet MSL) and
 * {@link GroundSpeed} (knots).
 */
public record HelicopterKinematicState(
    Instant time,
    Wgs84Position position,
    GeometricAltitude altitudeMsl,
    double headingDegrees,
    double trueAirspeedKnots,
    GroundSpeed groundSpeed,
    TrueTrack trueTrack,
    double verticalSpeedFpm,
    double turnRateDegPerSec,
    boolean hovering,
    boolean onGround) {

  public HelicopterKinematicState {
    Objects.requireNonNull(time, "time must not be null");
    Objects.requireNonNull(position, "position must not be null");
    Objects.requireNonNull(altitudeMsl, "altitudeMsl must not be null");
    Objects.requireNonNull(groundSpeed, "groundSpeed must not be null");
    if (!Double.isFinite(headingDegrees)) {
      throw new IllegalArgumentException("headingDegrees must be finite");
    }
    if (!Double.isFinite(trueAirspeedKnots) || trueAirspeedKnots < 0.0) {
      throw new IllegalArgumentException(
          "trueAirspeedKnots must be finite and >= 0: " + trueAirspeedKnots);
    }
    if (!Double.isFinite(verticalSpeedFpm)) {
      throw new IllegalArgumentException("verticalSpeedFpm must be finite");
    }
    if (!Double.isFinite(turnRateDegPerSec)) {
      throw new IllegalArgumentException("turnRateDegPerSec must be finite");
    }
    headingDegrees = Wgs84Geodesy.normalizeDegrees360(headingDegrees);
  }

  /** Convenience factory for initializing an airborne or grounded helicopter state in calm air. */
  public static HelicopterKinematicState initial(
      Instant time,
      Wgs84Position position,
      double altitudeFeetMsl,
      double headingDegrees,
      double trueAirspeedKnots,
      boolean onGround) {
    double normalizedHeading = Wgs84Geodesy.normalizeDegrees360(headingDegrees);
    GroundSpeed gs = GroundSpeed.of(trueAirspeedKnots, SpeedUnit.KNOTS);
    TrueTrack track = trueAirspeedKnots > 0.0 ? TrueTrack.ofDegrees(normalizedHeading) : null;
    return new HelicopterKinematicState(
        time,
        position,
        GeometricAltitude.aboveMeanSeaLevel(altitudeFeetMsl, AltitudeUnit.FEET),
        normalizedHeading,
        trueAirspeedKnots,
        gs,
        track,
        0.0,
        0.0,
        !onGround && trueAirspeedKnots == 0.0,
        onGround);
  }
}
