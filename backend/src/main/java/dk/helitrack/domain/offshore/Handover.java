package dk.helitrack.domain.offshore;

import java.time.Instant;

/**
 * One operator gives the watch to the next (Sub-Task 3.5.6).
 *
 * @param number from 1, without gaps
 * @param from the end of the last handover, so that nothing is left out
 * @param until when this one was recorded. The report has what was in the log at this time
 */
public record Handover(
    int number, Instant from, Instant until, String handedOverBy, String takenOverBy, String remarks) {

  public static final int MAX_REMARKS_LENGTH = 2_000;

  public Handover {
    handedOverBy = operator(handedOverBy, "operator who hands over");
    takenOverBy = operator(takenOverBy, "operator who takes over");
    remarks = clean(remarks);
    FlightPlan.check(
        !handedOverBy.equalsIgnoreCase(takenOverBy), "Somebody else has to take over the watch");
    FlightPlan.check(
        remarks.length() <= MAX_REMARKS_LENGTH,
        "The remarks are longer than " + MAX_REMARKS_LENGTH + " characters");
  }

  /** PostgreSQL refuses a NUL, and a line break would spoil a line of the log. */
  static String clean(String text) {
    return text == null ? "" : text.replaceAll("[\\s\\p{Cntrl}]+", " ").strip();
  }

  static String operator(String name, String who) {
    String clean = clean(name);
    FlightPlan.check(
        !clean.isEmpty() && clean.length() <= OffshoreFlight.MAX_OPERATOR_LENGTH,
        "The "
            + who
            + " is missing or longer than "
            + OffshoreFlight.MAX_OPERATOR_LENGTH
            + " characters");
    return clean;
  }
}
