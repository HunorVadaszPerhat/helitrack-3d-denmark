package dk.helitrack.domain.offshore;

import java.time.Instant;

/**
 * What was heard of an active flight (Sub-Task 3.5.2), or that nothing was (Sub-Task 3.5.3).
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
    RADAR_SERVICE_OFF,
    /**
     * Not heard, but there is no doubt that the aircraft is safe: somebody else has seen or heard
     * it. Counts like {@link #OPERATIONS_NORMAL}.
     */
    CONFIRMED_SAFE,
    /** The operations room has called, and nobody answered. */
    NO_CONTACT;

    /** What an aircraft on a helideck can report. */
    boolean fitsOnDeck() {
      return this == TAKE_OFF
          || this == OPERATIONS_NORMAL
          || this == CONFIRMED_SAFE
          || this == NO_CONTACT;
    }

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
        kind != Kind.NO_CONTACT || nextEstimate == null,
        "Without contact there is no new estimate");
    FlightPlan.check(
        nextEstimate == null || nextEstimate.isAfter(at),
        "The estimate for the next place must be later than the report");
  }
}
