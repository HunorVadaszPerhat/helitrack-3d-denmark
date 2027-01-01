package dk.helitrack.adapter.in.simulator;

/**
 * Control target passed into {@link HelicopterKinematicsEngine} for one fixed simulation step
 * (Sub-Task 1.4.1).
 *
 * <p>Supports three pilot control modes:
 *
 * <ul>
 *   <li><b>Heading hold</b> ({@code commandedTurnRateDegPerSec == null}, {@code hoverHold == false}):
 *       turns smoothly toward {@code targetHeadingDegrees} within the helicopter's turn-rate limit.
 *   <li><b>Constant-rate turn</b> ({@code commandedTurnRateDegPerSec != null}): holds a steady turn
 *       rate (for example {@code +3.0 °/s} for a standard rate-one right turn), clamped by the
 *       performance envelope.
 *   <li><b>Earth-fixed hover</b> ({@code hoverHold == true}): decelerates to {@code 0 kt} ground
 *       speed and holds station against wind (for example during offshore wind-farm hoist
 *       operations), while still allowing controlled yaw and vertical altitude changes.
 * </ul>
 */
public record FlightCommand(
    double targetAirspeedKnots,
    Double targetHeadingDegrees,
    Double commandedTurnRateDegPerSec,
    double targetAltitudeFeet,
    boolean hoverHold,
    Double maxDescentFeetPerMinute) {

  public FlightCommand {
    if (!Double.isFinite(targetAirspeedKnots) || targetAirspeedKnots < 0.0) {
      throw new IllegalArgumentException(
          "targetAirspeedKnots must be finite and >= 0: " + targetAirspeedKnots);
    }
    if (targetHeadingDegrees != null && !Double.isFinite(targetHeadingDegrees)) {
      throw new IllegalArgumentException(
          "targetHeadingDegrees must be finite: " + targetHeadingDegrees);
    }
    if (commandedTurnRateDegPerSec != null && !Double.isFinite(commandedTurnRateDegPerSec)) {
      throw new IllegalArgumentException(
          "commandedTurnRateDegPerSec must be finite: " + commandedTurnRateDegPerSec);
    }
    if (!Double.isFinite(targetAltitudeFeet)) {
      throw new IllegalArgumentException(
          "targetAltitudeFeet must be finite: " + targetAltitudeFeet);
    }
    if (targetHeadingDegrees != null) {
      targetHeadingDegrees = Wgs84Geodesy.normalizeDegrees360(targetHeadingDegrees);
    }
  }

  /** Commands normal cruise/climb/descent toward a target airspeed, heading, and altitude. */
  public static FlightCommand cruise(
      double targetAirspeedKnots, double targetHeadingDegrees, double targetAltitudeFeet) {
    return new FlightCommand(
        targetAirspeedKnots, targetHeadingDegrees, null, targetAltitudeFeet, false, null);
  }

  /** The same command, but without sinking faster than this. Null sets no limit. */
  public FlightCommand sinkingAtMost(Double feetPerMinute) {
    return new FlightCommand(
        targetAirspeedKnots,
        targetHeadingDegrees,
        commandedTurnRateDegPerSec,
        targetAltitudeFeet,
        hoverHold,
        feetPerMinute);
  }

  /**
   * Commands a sustained turn at {@code turnRateDegPerSec} (positive right/clockwise, negative
   * left/counter-clockwise) while holding {@code targetAirspeedKnots} and {@code
   * targetAltitudeFeet}.
   */
  public static FlightCommand constantRateTurn(
      double targetAirspeedKnots, double turnRateDegPerSec, double targetAltitudeFeet) {
    return new FlightCommand(
        targetAirspeedKnots, null, turnRateDegPerSec, targetAltitudeFeet, false, null);
  }

  /**
   * Commands an earth-fixed station-keeping hover at {@code targetAltitudeFeet}, turning the nose
   * toward {@code targetHeadingDegrees} (typically into wind).
   */
  public static FlightCommand hover(double targetAltitudeFeet, double targetHeadingDegrees) {
    return new FlightCommand(0.0, targetHeadingDegrees, null, targetAltitudeFeet, true, null);
  }
}
