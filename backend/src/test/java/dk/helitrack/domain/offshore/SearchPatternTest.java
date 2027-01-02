package dk.helitrack.domain.offshore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.offshore.SearchPattern.Kind;
import dk.helitrack.domain.offshore.SearchPattern.Leg;
import dk.helitrack.domain.offshore.SearchRules.Circle;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * 3.5.5: "Leg lengths and turns match the textbook geometry for a given track spacing." The expected
 * numbers are typed from the US Coast Guard Auxiliary guide, see docs/adr/0024-search-patterns.md.
 */
class SearchPatternTest {

  private static final Wgs84Position CENTRE = Wgs84Position.of(56, 7);

  @Test
  @DisplayName("3.5.5 expanding square: 1, 1, 2, 2, 3, 3 track spacings, all turns 90° right")
  void expandingSquare() {
    SearchPattern pattern = pattern(Kind.EXPANDING_SQUARE, 2.5, 0, 1);
    assertThat(pattern.start()).as("starts at the centre").isEqualTo(CENTRE);
    assertThat(lengths(pattern)).containsExactly(1.0, 1.0, 2.0, 2.0, 3.0, 3.0, 4.0, 4.0, 5.0);
    assertThat(courses(pattern)).containsExactly(0L, 90L, 180L, 270L, 0L, 90L, 180L, 270L, 0L);
    assertThat(turns(pattern)).containsExactly(0.0, 90.0, 90.0, 90.0, 90.0, 90.0, 90.0, 90.0, 90.0);
    // Worked out on squared paper: miles to the north and to the east of the centre.
    assertThat(corners(pattern))
        .containsExactly(
            "1 0", "1 1", "-1 1", "-1 -1", "2 -1", "2 2", "-2 2", "-2 -2", "3 -2");
  }

  @Test
  @DisplayName("3.5.5 sector search: nine legs of one track spacing, turns of 120° right")
  void sector() {
    SearchPattern pattern = pattern(Kind.SECTOR, 1.9, 0, 2);
    assertThat(pattern.start()).isEqualTo(CENTRE);
    assertThat(lengths(pattern)).hasSize(9).containsOnly(2.0);
    // Legs 3, 6 and 9 go to the centre. The legs after them go straight on.
    assertThat(courses(pattern)).containsExactly(0L, 120L, 240L, 240L, 0L, 120L, 120L, 240L, 0L);
    assertThat(turns(pattern)).containsExactly(0.0, 120.0, 120.0, 0.0, 120.0, 120.0, 0.0, 120.0, 120.0);
    for (int leg : List.of(3, 6, 9)) {
      assertThat(FlightPlan.nauticalMiles(CENTRE, pattern.legs().get(leg - 1).end()))
          .as("end of leg %d", leg)
          .isCloseTo(0, within(1e-6));
    }
    assertThat(pattern.reachNm()).isEqualTo(2);
  }

  @Test
  @DisplayName("3.5.5 parallel track: starts half a track spacing inside the corner")
  void parallelTrack() {
    SearchPattern pattern = pattern(Kind.PARALLEL_TRACK, 2, 0, 1);
    // A square of 4 by 4 miles: four tracks of 3 miles, and 1 mile between them.
    assertThat(corner(pattern.start())).isEqualTo("-1.5 -1.5");
    assertThat(lengths(pattern)).containsExactly(3.0, 1.0, 3.0, 1.0, 3.0, 1.0, 3.0);
    assertThat(courses(pattern)).containsExactly(0L, 90L, 180L, 90L, 0L, 90L, 180L);
    assertThat(turns(pattern)).containsExactly(0.0, 90.0, 90.0, -90.0, -90.0, 90.0, 90.0);
    assertThat(corner(pattern.legs().getLast().end())).isEqualTo("-1.5 1.5");
  }

  @ParameterizedTest
  @EnumSource(Kind.class)
  @DisplayName("The first leg goes in the direction of the drift, and the pattern turns with it")
  void alongTheDrift(Kind kind) {
    SearchPattern north = pattern(kind, 2, 0, 0.5);
    SearchPattern turned = pattern(kind, 2, 250, 0.5);
    assertThat(courses(turned))
        .containsExactlyElementsOf(
            north.legs().stream().map(leg -> Math.round(leg.courseDegrees() + 250) % 360).toList());
    assertThat(lengths(turned)).isEqualTo(lengths(north));
    for (int i = 0; i < north.legs().size(); i++) {
      assertThat(FlightPlan.nauticalMiles(CENTRE, turned.legs().get(i).end()))
          .isCloseTo(
              FlightPlan.nauticalMiles(CENTRE, north.legs().get(i).end()), within(1e-6));
    }
  }

  @ParameterizedTest
  @EnumSource(Kind.class)
  @DisplayName("On the ellipsoid, each leg is as long as the table says")
  void positionsFitTheLengths(Kind kind) {
    SearchPattern pattern = pattern(kind, 10, 33, 1);
    Wgs84Position from = pattern.start();
    for (Leg leg : pattern.legs()) {
      assertThat(FlightPlan.nauticalMiles(from, leg.end()))
          .isCloseTo(leg.lengthNm(), within(0.001 * leg.lengthNm()));
      from = leg.end();
    }
  }

  @ParameterizedTest
  @CsvSource({
    "EXPANDING_SQUARE, 1.7, 1", "EXPANDING_SQUARE, 1.5, 1", "EXPANDING_SQUARE, 0.2, 1",
    "EXPANDING_SQUARE, 6.3, 0.4", "PARALLEL_TRACK, 1.7, 1", "PARALLEL_TRACK, 1.5, 1",
    "PARALLEL_TRACK, 0.2, 1", "PARALLEL_TRACK, 6.3, 0.4"
  })
  @DisplayName("The tracks leave no gap in the circle; only outside of a turn it is a little further")
  void coversTheCircle(Kind kind, double radius, double spacing) {
    SearchPattern pattern = pattern(kind, radius, 0, spacing);
    assertThat(pattern.reachNm()).isGreaterThanOrEqualTo(radius);
    List<double[]> track = new ArrayList<>(List.of(offset(pattern.start())));
    pattern.legs().forEach(leg -> track.add(offset(leg.end())));
    for (double distance = 0; distance <= radius; distance += radius / 20) {
      for (int bearing = 0; bearing < 360; bearing += 5) {
        double north = distance * Math.cos(Math.toRadians(bearing));
        double east = distance * Math.sin(Math.toRadians(bearing));
        // Each track covers half a track spacing to its sides and beyond its ends. So outside of a
        // turn, the way to the track is the diagonal at most.
        assertThat(inStrip(track, north, east, spacing / 2 + 0.002))
            .as("%.2f NM at %d degrees", distance, bearing)
            .isTrue();
      }
    }
  }

  @ParameterizedTest
  @CsvSource({"0.1, 6, PT1M", "0.5, 10, PT3M", "0.4, 8, PT3M", "1.0, 12, PT5M"})
  @DisplayName("The time of a sector search is nine times the time in the guide's chart")
  void timingChart(double spacing, double knots, Duration oneLeg) {
    assertThat(pattern(Kind.SECTOR, 1, 0, spacing).flightTime(knots))
        .isCloseTo(oneLeg.multipliedBy(9), Duration.ofMillis(2));
  }

  @Test
  @DisplayName("A track spacing that no crew could fly is refused with a reason")
  void refused() {
    for (double spacing : new double[] {0, -1, 0.05, 51, Double.NaN}) {
      assertThatThrownBy(() -> pattern(Kind.SECTOR, 2, 0, spacing))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessage("The track spacing must be between 0.1 and 50 NM");
    }
    assertThatThrownBy(() -> pattern(Kind.PARALLEL_TRACK, 20, 0, 0.1))
        .hasMessage("This track spacing needs 799 legs. Enter a larger one");
    assertThatThrownBy(() -> pattern(Kind.EXPANDING_SQUARE, 20, 0, 0.1))
        .hasMessageContaining("Enter a larger one");
    assertThatThrownBy(() -> pattern(null, 2, 0, 1)).hasMessageContaining("missing");
  }

  private static SearchPattern pattern(Kind kind, double radius, double course, double spacing) {
    Circle area = new Circle(Instant.parse("2027-01-02T10:30:00Z"), CENTRE, radius, 0.3);
    return SearchPattern.of(kind, area, course, spacing);
  }

  private static List<Double> lengths(SearchPattern pattern) {
    return pattern.legs().stream().map(Leg::lengthNm).toList();
  }

  private static List<Double> turns(SearchPattern pattern) {
    return pattern.legs().stream().map(Leg::turnDegrees).toList();
  }

  private static List<Long> courses(SearchPattern pattern) {
    return pattern.legs().stream().map(leg -> Math.round(leg.courseDegrees()) % 360).toList();
  }

  private static List<String> corners(SearchPattern pattern) {
    return pattern.legs().stream().map(leg -> corner(leg.end())).toList();
  }

  /** Miles to the north and to the east of the centre, to a tenth. */
  private static String corner(Wgs84Position position) {
    double[] offset = offset(position);
    return tenth(offset[0]) + " " + tenth(offset[1]);
  }

  private static String tenth(double miles) {
    double rounded = Math.round(miles * 10) / 10.0;
    return rounded == Math.rint(rounded) ? String.valueOf((long) rounded) : String.valueOf(rounded);
  }

  /** Measured along the meridian and the parallel, so without the code under test. */
  private static double[] offset(Wgs84Position position) {
    double latitude = position.latitudeDegrees();
    double longitude = position.longitudeDegrees();
    return new double[] {
      Math.signum(latitude - 56)
          * FlightPlan.nauticalMiles(CENTRE, Wgs84Position.of(latitude, 7)),
      Math.signum(longitude - 7)
          * FlightPlan.nauticalMiles(
              Wgs84Position.of(latitude, 7), Wgs84Position.of(latitude, longitude))
    };
  }

  /** The pattern of this test goes north and east, so a strip is a simple rectangle. */
  private static boolean inStrip(List<double[]> track, double north, double east, double half) {
    for (int i = 1; i < track.size(); i++) {
      double[] a = track.get(i - 1);
      double[] b = track.get(i);
      if (north >= Math.min(a[0], b[0]) - half
          && north <= Math.max(a[0], b[0]) + half
          && east >= Math.min(a[1], b[1]) - half
          && east <= Math.max(a[1], b[1]) + half) {
        return true;
      }
    }
    return false;
  }
}
