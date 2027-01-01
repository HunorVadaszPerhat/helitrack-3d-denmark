package dk.helitrack.adapter.in.simulator;

import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.ReportQuality;
import dk.helitrack.domain.model.Wgs84Position;
import java.util.Objects;
import java.util.Set;

/**
 * Satellite navigation interference inside a scenario (Sub-Task 3.3.4, scenario S5).
 *
 * <p>Inside the circle, aircraft lose their position integrity. The chosen ones are spoofed
 * instead: they report a position some miles away and, as in reality, believe in it.
 *
 * @param startSeconds start, counted from the start of the scenario
 * @param spoofed aircraft whose position jumps
 */
public record ScenarioInterference(
    Wgs84Position centre,
    double radiusNm,
    int startSeconds,
    int durationSeconds,
    Set<Icao24> spoofed,
    double jumpNorthNm,
    double jumpEastNm) {

  /** What a healthy ADS-B transponder reports. Fits the simulated noise of 10 m. */
  static final ReportQuality GOOD_QUALITY = ReportQuality.of(8, 9, 3, false);

  /** No integrity at all. */
  static final ReportQuality JAMMED_QUALITY = ReportQuality.of(0, 0, 3, false);

  private static final double METRES_PER_NM = 1_852;

  public ScenarioInterference {
    Objects.requireNonNull(centre, "centre must not be null");
    spoofed = Set.copyOf(spoofed);
    if (!(radiusNm > 0) || startSeconds < 0 || durationSeconds <= 0) {
      throw new IllegalArgumentException("radius and duration must be > 0, start >= 0");
    }
  }

  boolean affects(Wgs84Position truth, double secondsSinceStart) {
    return secondsSinceStart >= startSeconds
        && secondsSinceStart < startSeconds + durationSeconds
        && Wgs84Geodesy.distanceNauticalMiles(centre, truth) <= radiusNm;
  }

  boolean spoofs(Icao24 icao24) {
    return spoofed.contains(icao24);
  }

  Wgs84Position displace(Wgs84Position position) {
    return Wgs84Geodesy.displace(
        position, jumpNorthNm * METRES_PER_NM, jumpEastNm * METRES_PER_NM);
  }
}
