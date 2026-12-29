package dk.helitrack.adapter.in.simulator;

/**
 * Physical performance envelope for a simulated helicopter type, bounding airspeed, acceleration,
 * climb/descent rates, turn rate, and altitude ceiling (Sub-Task 1.4.1).
 */
public record HelicopterPerformanceProfile(
    String icaoTypeDesignator,
    double maxAirspeedKnots,
    double maxAccelerationKnotsPerSec,
    double maxDecelerationKnotsPerSec,
    double maxClimbRateFpm,
    double maxDescentRateFpm,
    double maxVerticalAccelFpmPerSec,
    double maxTurnRateDegPerSec,
    double serviceCeilingFeet,
    double minAltitudeFeet) {

  /** Leonardo AW139 offshore North Sea shuttle (Esbjerg to Tyra East / Halfdan). */
  public static final HelicopterPerformanceProfile AW139_OFFSHORE =
      new HelicopterPerformanceProfile(
          "AW39", 155.0, 4.0, 5.0, 1_800.0, 1_500.0, 300.0, 3.0, 15_000.0, 0.0);

  /** Airbus H145 offshore wind-farm hoist and HEMS air ambulance helicopter. */
  public static final HelicopterPerformanceProfile H145_HOIST =
      new HelicopterPerformanceProfile(
          "EC45", 135.0, 3.5, 4.5, 1_400.0, 1_200.0, 250.0, 3.0, 12_000.0, 0.0);

  /** AgustaWestland AW101 Merlin search-and-rescue helicopter. */
  public static final HelicopterPerformanceProfile AW101_SAR =
      new HelicopterPerformanceProfile(
          "EH10", 150.0, 3.5, 4.5, 1_600.0, 1_400.0, 250.0, 3.0, 13_000.0, 0.0);

  /** Robinson R44 light general-aviation training helicopter (Roskilde circuits). */
  public static final HelicopterPerformanceProfile R44_TRAINING =
      new HelicopterPerformanceProfile(
          "R44", 110.0, 3.0, 4.0, 1_000.0, 900.0, 200.0, 3.0, 10_000.0, 0.0);

  public HelicopterPerformanceProfile {
    if (icaoTypeDesignator == null || icaoTypeDesignator.isBlank()) {
      throw new IllegalArgumentException("icaoTypeDesignator must not be blank");
    }
    requirePositive(maxAirspeedKnots, "maxAirspeedKnots");
    requirePositive(maxAccelerationKnotsPerSec, "maxAccelerationKnotsPerSec");
    requirePositive(maxDecelerationKnotsPerSec, "maxDecelerationKnotsPerSec");
    requirePositive(maxClimbRateFpm, "maxClimbRateFpm");
    requirePositive(maxDescentRateFpm, "maxDescentRateFpm");
    requirePositive(maxVerticalAccelFpmPerSec, "maxVerticalAccelFpmPerSec");
    requirePositive(maxTurnRateDegPerSec, "maxTurnRateDegPerSec");
    if (!Double.isFinite(minAltitudeFeet)
        || !Double.isFinite(serviceCeilingFeet)
        || serviceCeilingFeet <= minAltitudeFeet) {
      throw new IllegalArgumentException("serviceCeilingFeet must exceed minAltitudeFeet");
    }
  }

  private static void requirePositive(double value, String name) {
    if (!Double.isFinite(value) || value <= 0.0) {
      throw new IllegalArgumentException(name + " must be positive: " + value);
    }
  }
}
