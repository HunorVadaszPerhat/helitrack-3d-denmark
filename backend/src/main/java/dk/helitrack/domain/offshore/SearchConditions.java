package dk.helitrack.domain.offshore;

import dk.helitrack.domain.model.Wgs84Position;
import java.time.Instant;

/**
 * What an operator has entered for the search (Sub-Task 3.5.4). Each entry replaces the one before.
 *
 * @param entry number of this entry for the flight, from 1
 * @param wind null to take the wind from the weather station
 * @param current null if nobody knows it
 * @param position null if nobody has a better one than the air picture and the reports
 */
public record SearchConditions(
    int entry,
    SearchObject object,
    Wind wind,
    Current current,
    Position position,
    String enteredBy,
    Instant enteredAt) {

  /** Wind is named after where it comes from. */
  public record Wind(double fromDegrees, double knots) {

    /** Above this, the formulas for the drift have never been measured. */
    public static final double MAX_KNOTS = 100;

    public Wind {
      checkDegrees(fromDegrees, "The wind direction");
      FlightPlan.check(
          knots >= 0 && knots <= MAX_KNOTS, "The wind speed must be from 0 to 100 knots");
    }
  }

  /** The whole movement of the water. A current is named after where it goes. */
  public record Current(double towardsDegrees, double knots) {

    static final double MAX_KNOTS = 10;

    public Current {
      checkDegrees(towardsDegrees, "The direction of the current");
      FlightPlan.check(
          knots >= 0 && knots <= MAX_KNOTS, "The speed of the current must be from 0 to 10 knots");
    }
  }

  /** A position from outside, such as the one of a distress beacon. */
  public record Position(Wgs84Position position, Instant at, double errorNm) {

    static final double MAX_ERROR_NM = 100;

    public Position {
      FlightPlan.check(position != null && at != null, "A position needs a place and a time");
      FlightPlan.check(
          errorNm >= 0 && errorNm <= MAX_ERROR_NM, "The position error must be from 0 to 100 NM");
    }
  }

  public SearchConditions {
    enteredBy = enteredBy == null ? "" : enteredBy.strip();
    FlightPlan.check(
        !enteredBy.isEmpty() && enteredBy.length() <= OffshoreFlight.MAX_OPERATOR_LENGTH,
        "The operator is missing or longer than "
            + OffshoreFlight.MAX_OPERATOR_LENGTH
            + " characters");
    FlightPlan.check(object != null, "The search object is missing");
    if (entry < 1 || enteredAt == null) {
      throw new IllegalArgumentException("entry and enteredAt are required");
    }
  }

  private static void checkDegrees(double degrees, String what) {
    FlightPlan.check(degrees >= 0 && degrees <= 360, what + " must be from 0 to 360 degrees");
  }
}
