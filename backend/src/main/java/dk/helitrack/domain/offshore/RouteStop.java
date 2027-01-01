package dk.helitrack.domain.offshore;

/**
 * The next place on the route.
 *
 * @param minutesFromDeparture estimated time from the first take-off until the aircraft is there.
 *     With elapsed times, as in an official flight plan, a late departure moves every ETA.
 */
public record RouteStop(Place place, int minutesFromDeparture) {

  public RouteStop {
    FlightPlan.check(place != null, "Each stop needs a place");
  }
}
