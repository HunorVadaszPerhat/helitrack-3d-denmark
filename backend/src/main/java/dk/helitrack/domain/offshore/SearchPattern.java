package dk.helitrack.domain.offshore;

import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.offshore.SearchRules.Circle;
import dk.helitrack.domain.prediction.Wgs84Ellipsoid;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The way to fly over a search area (Sub-Task 3.5.5).
 *
 * <p>Turns, leg lengths and starting points are the ones of the US Coast Guard Auxiliary guide. See
 * docs/adr/0024-search-patterns.md. Courses are true, not magnetic.
 *
 * @param trackSpacingNm distance between two tracks side by side. In a sector search, the length of
 *     each leg
 * @param start the commence search point
 * @param reachNm the whole circle with this radius around the centre of the area is searched
 */
public record SearchPattern(
    Kind kind, double trackSpacingNm, Wgs84Position start, List<Leg> legs, double reachNm) {

  /** More than any crew can fly. It means that the track spacing is too small for the area. */
  public static final int MAX_LEGS = 200;

  public static final double MIN_TRACK_SPACING_NM = 0.1;
  public static final double MAX_TRACK_SPACING_NM = 50;

  /** A track spacing that just fits must not need one more track because of the last digit. */
  private static final double ROUNDING = 1e-9;

  public enum Kind {
    EXPANDING_SQUARE,
    PARALLEL_TRACK,
    SECTOR
  }

  /**
   * @param turnDegrees before this leg, positive to the right. 0 on the first leg, and where a
   *     sector search flies straight on over the centre
   * @param end where the next leg starts
   */
  public record Leg(
      double courseDegrees, double turnDegrees, double lengthNm, Wgs84Position end) {}

  private record Step(double turnDegrees, double lengthNm) {}

  public SearchPattern {
    Objects.requireNonNull(kind, "kind must not be null");
    Objects.requireNonNull(start, "start must not be null");
    legs = List.copyOf(legs);
  }

  /**
   * @param firstCourseDegrees the direction of the drift
   * @throws IllegalArgumentException if the track spacing does not fit; the message is for the
   *     operator
   */
  public static SearchPattern of(
      Kind kind, Circle area, double firstCourseDegrees, double trackSpacingNm) {
    if (kind == null) {
      throw new IllegalArgumentException("The search pattern is missing");
    }
    if (!(trackSpacingNm >= MIN_TRACK_SPACING_NM) || !(trackSpacingNm <= MAX_TRACK_SPACING_NM)) {
      throw new IllegalArgumentException(
          "The track spacing must be between 0.1 and 50 NM");
    }
    return switch (kind) {
      case EXPANDING_SQUARE -> expandingSquare(area, firstCourseDegrees, trackSpacingNm);
      case PARALLEL_TRACK -> parallelTrack(area, firstCourseDegrees, trackSpacingNm);
      case SECTOR -> sector(area, firstCourseDegrees, trackSpacingNm);
    };
  }

  public double lengthNm() {
    return legs.stream().mapToDouble(Leg::lengthNm).sum();
  }

  /** Without the time for turns. */
  public Duration flightTime(double knots) {
    return Duration.ofMillis(Math.round(lengthNm() / knots * 3_600_000));
  }

  /** From the centre outwards: 1, 1, 2, 2, 3, 3, ... track spacings, always to the right. */
  private static SearchPattern expandingSquare(Circle area, double course, double spacing) {
    // Each round has four legs. One leg more closes the last round on its first side.
    int rounds = Math.max(1, (int) Math.ceil(area.radiusNm() / spacing - 0.5 - ROUNDING));
    checkLegs(4L * rounds + 1);
    List<Step> steps = new ArrayList<>();
    for (int leg = 1; leg <= 4 * rounds + 1; leg++) {
      steps.add(new Step(leg == 1 ? 0 : 90, (leg + 1) / 2 * spacing));
    }
    return fly(Kind.EXPANDING_SQUARE, area, course, spacing, 0, steps, (rounds + 0.5) * spacing);
  }

  /**
   * Over a square around the circle, as wide as a whole number of tracks. The tracks stay half a
   * track spacing inside of it.
   */
  private static SearchPattern parallelTrack(Circle area, double course, double spacing) {
    int tracks = Math.max(2, (int) Math.ceil(2 * area.radiusNm() / spacing - ROUNDING));
    checkLegs(2L * tracks - 1);
    double across = (tracks - 1) * spacing;
    List<Step> steps = new ArrayList<>();
    steps.add(new Step(0, across));
    for (int track = 2; track <= tracks; track++) {
      double turn = track % 2 == 0 ? 90 : -90;
      steps.add(new Step(turn, spacing));
      steps.add(new Step(turn, across));
    }
    return fly(
        Kind.PARALLEL_TRACK, area, course, spacing, across / 2, steps, tracks * spacing / 2);
  }

  /** Three triangles that meet at the centre. Every leg is one track spacing long. */
  private static SearchPattern sector(Circle area, double course, double spacing) {
    List<Step> steps = new ArrayList<>();
    for (int leg = 1; leg <= 9; leg++) {
      steps.add(new Step(leg % 3 == 1 ? 0 : 120, spacing));
    }
    return fly(Kind.SECTOR, area, course, spacing, 0, steps, spacing);
  }

  private static void checkLegs(long legs) {
    if (legs > MAX_LEGS) {
      throw new IllegalArgumentException(
          "This track spacing needs " + legs + " legs. Enter a larger one");
    }
  }

  /**
   * @param back how far behind the centre, and to the left of it, the first leg starts
   */
  private static SearchPattern fly(
      Kind kind,
      Circle area,
      double firstCourse,
      double spacing,
      double back,
      List<Step> steps,
      double reach) {
    double course = firstCourse;
    double north = -back * cos(firstCourse) + back * sin(firstCourse);
    double east = -back * sin(firstCourse) - back * cos(firstCourse);
    Wgs84Position start = place(area.centre(), north, east);
    List<Leg> legs = new ArrayList<>();
    for (Step step : steps) {
      course += step.turnDegrees();
      north += step.lengthNm() * cos(course);
      east += step.lengthNm() * sin(course);
      legs.add(
          new Leg(
              Wgs84Ellipsoid.normalizeBearing(course),
              step.turnDegrees(),
              step.lengthNm(),
              place(area.centre(), north, east)));
    }
    return new SearchPattern(kind, spacing, start, legs, reach);
  }

  /** Every point is measured from the centre, so small errors do not add up from leg to leg. */
  private static Wgs84Position place(Wgs84Position centre, double northNm, double eastNm) {
    Wgs84Ellipsoid.DirectResult place =
        Wgs84Ellipsoid.direct(
            centre.latitudeDegrees(),
            centre.longitudeDegrees(),
            Math.toDegrees(Math.atan2(eastNm, northNm)),
            Math.hypot(northNm, eastNm) * FlightPlan.METRES_PER_NAUTICAL_MILE);
    return Wgs84Position.of(place.latitudeDegrees(), place.longitudeDegrees());
  }

  private static double cos(double degrees) {
    return Math.cos(Math.toRadians(degrees));
  }

  private static double sin(double degrees) {
    return Math.sin(Math.toRadians(degrees));
  }
}
