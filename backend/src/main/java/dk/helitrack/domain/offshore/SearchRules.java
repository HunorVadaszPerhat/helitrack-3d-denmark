package dk.helitrack.domain.offshore;

import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.offshore.SearchConditions.Current;
import dk.helitrack.domain.offshore.SearchConditions.Wind;
import dk.helitrack.domain.prediction.Wgs84Ellipsoid;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;

/**
 * How a search object drifts, and how large the area around it is (Sub-Task 3.5.4).
 *
 * <p>The method of the IAMSAR Manual, Volume II, for one moment in time. The object drifts with the
 * water and, pushed by the wind, through the water (leeway). The errors of the first position, of
 * the drift and of the searching aircraft are independent, so they add up as squares. See
 * docs/adr/0023-search-area.md.
 *
 * @param leeway for each search object
 * @param windCurrentPercent speed of the water that the wind sets in motion, in percent of the wind.
 *     Only used while the current is unknown: a known one contains it
 * @param windCurrentDegrees how far this water goes to the right of the wind
 * @param unknownCurrentKnots error of the drift while the current is unknown
 * @param driftErrorPercent error of the drift, in percent of it
 * @param searcherErrorNm how well the searching aircraft know their own position
 * @param firstSearchFactor size of the first search, in total probable errors
 */
public record SearchRules(
    Map<SearchObject, Leeway> leeway,
    double windCurrentPercent,
    double windCurrentDegrees,
    double unknownCurrentKnots,
    double driftErrorPercent,
    double searcherErrorNm,
    double firstSearchFactor) {

  /**
   * In percent of the wind speed.
   *
   * @param crosswindPercent how far it may go to the left or the right of the wind. Nobody knows to
   *     which side
   */
  public record Leeway(double downwindPercent, double crosswindPercent) {

    public Leeway {
      if (!(downwindPercent >= 0) || !(crosswindPercent >= 0)) {
        throw new IllegalArgumentException("Leeway must not be negative");
      }
    }
  }

  /**
   * Speed of the search object over the ground, and how wrong it may be.
   *
   * @param errorKnots probable error
   * @param divergenceKnots speed to the left or the right of the wind
   */
  public record Drift(
      double towardsDegrees, double knots, double errorKnots, double divergenceKnots) {}

  /** The area at one moment. It holds what left the last position, not what flew on from there. */
  public record Circle(Instant at, Wgs84Position centre, double radiusNm, double driftNm) {}

  public SearchRules {
    leeway = new EnumMap<>(leeway);
    if (leeway.size() != SearchObject.values().length) {
      throw new IllegalArgumentException("Every search object needs its leeway");
    }
    if (!(windCurrentPercent >= 0)
        || !Double.isFinite(windCurrentDegrees)
        || !(unknownCurrentKnots >= 0)
        || !(driftErrorPercent >= 0)
        || !(searcherErrorNm >= 0)
        || !(firstSearchFactor >= 1)) {
      throw new IllegalArgumentException("The settings for the search area are out of range");
    }
  }

  /**
   * @param current null if nobody knows it
   */
  public Drift drift(SearchObject object, Wind wind, Current current) {
    Leeway share = leeway.get(object);
    double downwind = wind.fromDegrees() + 180;
    Current water =
        current != null
            ? current
            : new Current(
                Wgs84Ellipsoid.normalizeBearing(downwind + windCurrentDegrees),
                wind.knots() * windCurrentPercent / 100);
    double leewayKnots = wind.knots() * share.downwindPercent() / 100;
    double east = east(leewayKnots, downwind) + east(water.knots(), water.towardsDegrees());
    double north = north(leewayKnots, downwind) + north(water.knots(), water.towardsDegrees());
    double knots = Math.hypot(east, north);
    return new Drift(
        Wgs84Ellipsoid.normalizeBearing(Math.toDegrees(Math.atan2(east, north))),
        knots,
        Math.hypot(knots * driftErrorPercent / 100, current != null ? 0 : unknownCurrentKnots),
        wind.knots() * share.crosswindPercent() / 100);
  }

  /**
   * The object may have gone to the left or the right of the wind. The manual searches a circle
   * around each of the two places. This is the circle around both.
   */
  public Circle circle(LastPosition last, Drift drift, Instant at) {
    double hours = Math.max(0, Duration.between(last.at(), at).toMillis() / 3_600_000.0);
    double driftNm = drift.knots() * hours;
    double driftError = drift.errorKnots() * hours;
    double totalError =
        Math.sqrt(
            last.errorNm() * last.errorNm()
                + searcherErrorNm * searcherErrorNm
                + driftError * driftError);
    Wgs84Ellipsoid.DirectResult centre =
        Wgs84Ellipsoid.direct(
            last.position().latitudeDegrees(),
            last.position().longitudeDegrees(),
            drift.towardsDegrees(),
            driftNm * FlightPlan.METRES_PER_NAUTICAL_MILE);
    return new Circle(
        at,
        Wgs84Position.of(centre.latitudeDegrees(), centre.longitudeDegrees()),
        firstSearchFactor * totalError + drift.divergenceKnots() * hours,
        driftNm);
  }

  private static double east(double knots, double towardsDegrees) {
    return knots * Math.sin(Math.toRadians(towardsDegrees));
  }

  private static double north(double knots, double towardsDegrees) {
    return knots * Math.cos(Math.toRadians(towardsDegrees));
  }
}
