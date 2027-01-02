package dk.helitrack.domain.offshore;

import dk.helitrack.domain.model.Callsign;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.prediction.Wgs84Ellipsoid;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * What the operations room knows about an offshore flight (Sub-Task 3.5.1).
 *
 * <p>Endurance and number on board may be unknown while the flight is planned, but not when it
 * flies. There is no place for names, on purpose ({@code HT-OFF-03}).
 *
 * @param provenance a plan for a simulated aircraft is never mixed up with one for a real aircraft
 * @param stops after the departure, in order; the last one is the destination
 * @param enduranceMinutes how long the fuel lasts from the first take-off, or null if unknown
 * @param peopleOnBoard crew and passengers, or null if unknown
 * @param cruiseKnots true airspeed, or null if unknown. Only the point of no return needs it: the
 *     difference to the planned speed over the ground is the expected wind (Sub-Task 3.5.2)
 */
public record FlightPlan(
    Callsign callsign,
    DataProvenance provenance,
    Instant plannedDeparture,
    Place departure,
    List<RouteStop> stops,
    Integer enduranceMinutes,
    Integer peopleOnBoard,
    Integer cruiseKnots) {

  /** What an active flight must have. */
  public enum Required {
    ENDURANCE("the endurance"),
    PEOPLE_ON_BOARD("the number of people on board");

    private final String text;

    Required(String text) {
      this.text = text;
    }

    public String text() {
      return text;
    }
  }

  static final int MAX_STOPS = 30;
  static final int MAX_MINUTES = 24 * 60;
  static final int MAX_PEOPLE = 99;

  static final int MIN_CRUISE_KNOTS = 50;
  static final int MAX_CRUISE_KNOTS = 200;

  /** Faster than any helicopter with a strong wind behind it, so a mistake. */
  static final double MAX_KNOTS = 250;

  private static final double METRES_PER_NAUTICAL_MILE = 1_852;

  public FlightPlan {
    check(callsign != null, "The callsign is missing");
    check(
        provenance == DataProvenance.LIVE || provenance == DataProvenance.SIMULATED,
        "Say whether the aircraft is LIVE or SIMULATED");
    check(plannedDeparture != null, "The planned departure time is missing");
    check(departure != null, "The departure is missing");
    check(departure.kind().isLanding(), "The departure must be an aerodrome or a helideck");
    check(stops != null && !stops.isEmpty(), "The route needs a destination");
    check(stops.size() <= MAX_STOPS, "The route can have at most " + MAX_STOPS + " stops");
    stops = List.copyOf(stops);
    check(
        stops.getLast().place().kind().isLanding(),
        "The destination must be an aerodrome or a helideck");
    checkTimes(departure, stops);
    if (enduranceMinutes != null) {
      check(
          enduranceMinutes >= 1 && enduranceMinutes <= MAX_MINUTES,
          "The endurance must be 1 to " + MAX_MINUTES + " minutes");
      RouteStop landing =
          stops.stream().filter(stop -> stop.place().kind().isLanding()).findFirst().orElseThrow();
      check(
          enduranceMinutes >= landing.minutesFromDeparture(),
          "The fuel lasts "
              + enduranceMinutes
              + " min, but the first landing at "
              + landing.place().name()
              + " is after "
              + landing.minutesFromDeparture()
              + " min");
    }
    check(
        peopleOnBoard == null || peopleOnBoard >= 1 && peopleOnBoard <= MAX_PEOPLE,
        "The number on board must be 1 to " + MAX_PEOPLE + ", crew included");
    check(
        cruiseKnots == null || cruiseKnots >= MIN_CRUISE_KNOTS && cruiseKnots <= MAX_CRUISE_KNOTS,
        "The cruise airspeed must be " + MIN_CRUISE_KNOTS + " to " + MAX_CRUISE_KNOTS + " kt");
  }

  /** What is still unknown. The flight can go only if this is empty. */
  public Set<Required> missing() {
    Set<Required> missing = EnumSet.noneOf(Required.class);
    if (enduranceMinutes == null) {
      missing.add(Required.ENDURANCE);
    }
    if (peopleOnBoard == null) {
      missing.add(Required.PEOPLE_ON_BOARD);
    }
    return missing;
  }

  /** Later steps alert somebody when a time has passed, so a wrong time must not get in. */
  private static void checkTimes(Place departure, List<RouteStop> stops) {
    Place from = departure;
    int before = 0;
    for (RouteStop stop : stops) {
      String name = stop.place().name();
      int minutes = stop.minutesFromDeparture() - before;
      check(minutes > 0, name + " must be later than " + from.name());
      check(
          stop.minutesFromDeparture() <= MAX_MINUTES,
          name + " is more than " + MAX_MINUTES + " minutes after the departure");
      double miles = nauticalMiles(from.position(), stop.place().position());
      check(
          miles <= MAX_KNOTS * minutes / 60,
          "%s is %.0f NM from %s, but planned only %d min later. Check position and time"
              .formatted(name, miles, from.name(), minutes));
      from = stop.place();
      before = stop.minutesFromDeparture();
    }
  }

  static double nauticalMiles(Wgs84Position from, Wgs84Position to) {
    return metres(from, to) / METRES_PER_NAUTICAL_MILE;
  }

  static double metres(Wgs84Position from, Wgs84Position to) {
    return Wgs84Ellipsoid.distanceMetres(
        from.latitudeDegrees(),
        from.longitudeDegrees(),
        to.latitudeDegrees(),
        to.longitudeDegrees());
  }

  /** The message is shown to the operator. */
  static void check(boolean condition, String message) {
    if (!condition) {
      throw new IllegalArgumentException(message);
    }
  }
}
