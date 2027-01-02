package dk.helitrack.domain.offshore;

import java.time.Instant;

/**
 * What the crew of an active flight has reported (Sub-Task 3.5.2).
 *
 * @param at when it happened, not when it was entered
 * @param stop number of the stop on the route, from 1. Only for {@link Kind#POSITION} and {@link
 *     Kind#LANDING}, null otherwise
 * @param nextEstimate when the crew expects to be at the next stop, or null if they gave no new time
 */
public record FlightReport(Kind kind, Instant at, Integer stop, Instant nextEstimate) {

  public enum Kind {
    /** Passed a reporting point. */
    POSITION,
    /** Landed on the way. The landing at the destination ends the flight instead. */
    LANDING,
    /** Took off again after such a landing. */
    TAKE_OFF,
    /** All is well between two points. */
    OPERATIONS_NORMAL,
    /** "Radar contact": the crew need not report positions until the service ends. */
    RADAR_SERVICE_ON,
    RADAR_SERVICE_OFF;

    boolean needsStop() {
      return this == POSITION || this == LANDING;
    }
  }

  public FlightReport {
    FlightPlan.check(kind != null, "Say what was reported");
    FlightPlan.check(at != null, "The time of the report is missing");
    FlightPlan.check(
        kind.needsStop() == (stop != null),
        kind.needsStop() ? "Say which place was reached" : "Only a position or landing has a place");
    FlightPlan.check(
        nextEstimate == null || nextEstimate.isAfter(at),
        "The estimate for the next place must be later than the report");
  }
}
