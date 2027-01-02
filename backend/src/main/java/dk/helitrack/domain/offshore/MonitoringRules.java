package dk.helitrack.domain.offshore;

import java.time.Duration;

/**
 * Times for following an offshore flight (Sub-Task 3.5.2).
 *
 * @param longLeg if there is more time than this between two reporting points, operations-normal
 *     calls are needed in between
 * @param operationsNormalAfter time from the last report to such a call
 * @param finalReserve fuel that must be left after the landing, for the point of no return
 * @param estimateTolerance an estimate that is wrong by more than this should be given again
 */
public record MonitoringRules(
    Duration longLeg,
    Duration operationsNormalAfter,
    Duration finalReserve,
    Duration estimateTolerance) {

  /** AIP Denmark ENR 1.1, 8.3.1 (AIRAC AMDT 01/24); CAT.OP.MPA.191; SERA.8020(b). */
  public static final MonitoringRules DENMARK =
      new MonitoringRules(
          Duration.ofMinutes(20),
          Duration.ofMinutes(15),
          Duration.ofMinutes(30),
          Duration.ofMinutes(2));

  public MonitoringRules {
    if (!operationsNormalAfter.isPositive() || operationsNormalAfter.compareTo(longLeg) > 0) {
      throw new IllegalArgumentException(
          "The operations-normal call must come after more than 0 minutes, and not after more than"
              + " the time between points that makes it necessary");
    }
    if (finalReserve.isNegative() || estimateTolerance.isNegative()) {
      throw new IllegalArgumentException("Reserve and tolerance must not be negative");
    }
  }
}
