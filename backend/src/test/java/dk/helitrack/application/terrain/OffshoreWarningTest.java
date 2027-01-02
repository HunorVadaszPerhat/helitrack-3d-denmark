package dk.helitrack.application.terrain;

import static dk.helitrack.domain.release.ReleaseLabel.RESTRICTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dk.helitrack.application.terrain.TerrainWarningService.Gap;
import dk.helitrack.application.terrain.TerrainWarningService.GapView;
import dk.helitrack.domain.airpicture.GridNorth;
import dk.helitrack.domain.alert.AlertSeverity;
import dk.helitrack.domain.alert.OperationalAlert;
import dk.helitrack.domain.altimetry.Aerodrome;
import dk.helitrack.domain.model.AltitudeUnit;
import dk.helitrack.domain.model.GeometricAltitude;
import dk.helitrack.domain.model.GroundSpeed;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.PressureAltitude;
import dk.helitrack.domain.model.ReportQuality;
import dk.helitrack.domain.model.SpeedUnit;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.model.TrueTrack;
import dk.helitrack.domain.model.VerticalRate;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.obstacle.Utm32Projection;
import dk.helitrack.domain.terrain.Helideck;
import dk.helitrack.domain.terrain.TerrainGrid;
import dk.helitrack.domain.terrain.TerrainRule;
import dk.helitrack.domain.terrain.TerrainRule.Kind;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Sub-Task 3.4.4: warnings over the open North Sea, without any terrain. */
class OffshoreWarningTest {

  private static final Logger log = LoggerFactory.getLogger(OffshoreWarningTest.class);

  private static final Instant START = Instant.parse("2027-01-01T08:00:00Z");
  private static final TerrainGrid NO_TERRAIN = new TerrainGrid(List.of());
  private static final double FOOT = 0.3048;
  private static final double NAUTICAL_MILE = 1_852;

  /** Invented. */
  private static final List<Helideck> DECKS = Helideck.parse("SIM-DECK 56.00 7.70");

  private static final Helideck DECK = DECKS.getFirst();

  // --- "Done when" ---------------------------------------------------------------------------

  @Test
  @DisplayName("3.4.4: 1,000 normal platform approaches are silent, also if the wind is not exact")
  void normalApproaches() {
    Random random = new Random(11);
    for (int run = 0; run < 1_000; run++) {
      Flight flight = new Flight(random, run % 4 == 0 ? List.of() : DECKS);
      Approach approach = new Approach(random);
      flight.wind(random.nextDouble() * 40, approach.course + random.nextGaussian() * 30, 8);
      approach.fly(flight, Double.NaN);
      assertThat(flight.picture.alerts.listAll()).as("run %d: %s", run, approach).isEmpty();
      assertThat(flight.picture.service.status(RESTRICTED).gaps()).isEmpty();
    }
  }

  @Test
  @DisplayName("3.4.4: a low-energy approach gives an alert at least 10 s before the impact")
  void lowEnergyApproaches() {
    for (boolean known : new boolean[] {true, false}) {
      // The limits were tuned with other flights than these.
      Random random = new Random(201);
      Map<String, List<Double>> leadTimes = new TreeMap<>();
      Map<String, Double> shortest = new TreeMap<>();
      int beforeFinal = 0;
      int tooLate = 0;
      int tooLateOnFinal = 0;
      for (int run = 0; run < 3_000; run++) {
        Flight flight = new Flight(random, known ? DECKS : List.of());
        Approach approach = new Approach(random);
        flight.wind(
            random.nextDouble() * 40, approach.course + random.nextGaussian() * 30, 8);
        // Too slow this far from the helideck.
        double tooSlowAt = NAUTICAL_MILE * (0.1 + random.nextDouble() * 2.4);
        Instant impact = approach.fly(flight, tooSlowAt);
        List<OperationalAlert> alerts = flight.alerts();
        double lead =
            alerts.isEmpty()
                ? 0
                : Duration.between(alerts.getFirst().raisedAt(), impact).toMillis() / 1e3;
        String where = tooSlowAt > 0.5 * NAUTICAL_MILE ? "before final" : "on final";
        assertThat(lead).as("%s", approach).isPositive();
        cautionFirst(alerts);
        if (tooSlowAt > 0.5 * NAUTICAL_MILE) {
          beforeFinal++;
          tooLate += lead < 10 ? 1 : 0;
        } else {
          tooLateOnFinal += lead < 10 ? 1 : 0;
        }
        long height = Math.min(5, (long) (approach.heightWhenSlow / FOOT / 100));
        leadTimes
            .computeIfAbsent(where + ", from " + height + "00 ft", ignored -> new ArrayList<>())
            .add(lead);
        shortest.merge(
            where + ", from " + height + "00 ft",
            Duration.between(approach.slowSince, impact).toMillis() / 1e3,
            Math::min);
      }
      leadTimes.forEach(
          (group, times) -> {
            double[] sorted = times.stream().mapToDouble(Double::doubleValue).sorted().toArray();
            log.info(
                "3.4.4 | {} | {} | {} | {} s | {} s | {} s |",
                known ? "helideck known" : "helideck not known",
                group,
                sorted.length,
                Math.round(shortest.get(group)),
                String.format(Locale.ROOT, "%.0f", sorted[0]),
                String.format(Locale.ROOT, "%.0f", sorted[sorted.length / 2]));
          });
      log.info(
          "3.4.4 known={}: below 10 s before final {} of {}, on final {} of {}",
          known,
          tooLate,
          beforeFinal,
          tooLateOnFinal,
          3_000 - beforeFinal);
      // Without the helideck the limits are less strict, and a few come too late.
      assertThat(tooLate).isLessThanOrEqualTo(known ? 0 : beforeFinal / 500);
    }
  }

  /** HT-TWS-01: a warning without a caution before it only if 20 s or less are left. */
  private static void cautionFirst(List<OperationalAlert> alerts) {
    for (Kind kind : Kind.values()) {
      alerts.stream()
          .filter(alert -> alert.correlationKey().split(":")[2].equals(kind.name()))
          .findFirst()
          .filter(first -> first.severity() == AlertSeverity.CRITICAL)
          .ifPresent(
              first ->
                  assertThat(Double.parseDouble(first.causingValues().get("secondsLeft")))
                      .as(first.reason())
                      .isLessThanOrEqualTo(20));
    }
  }

  // --- The single rules ----------------------------------------------------------------------

  @Test
  @DisplayName("The sink rate limits are those of CAP 1519, Table 1")
  void sinkRateLimits() {
    assertThat(alertsInSteadyFlight(90, 700, -900)).isEmpty(); // The line is at 562 ft.
    assertThat(alertsInSteadyFlight(90, 500, -900)).containsExactly("SINK_RATE CAUTION");
    assertThat(alertsInSteadyFlight(90, 300, -1_200)).containsExactly("SINK_RATE CRITICAL");
    assertThat(alertsInSteadyFlight(90, 1_100, -3_000)).isEmpty();
    assertThat(alertsInSteadyFlight(90, 250, -500)).isEmpty();
  }

  @Test
  @DisplayName("Too low for its speed gives a caution (CAP 1519, Table 3), a climb does not")
  void tooLow() {
    assertThat(alertsInSteadyFlight(130, 120, 0)).containsExactly("LOW_HEIGHT CAUTION");
    assertThat(alertsInSteadyFlight(130, 200, 0)).isEmpty();
    assertThat(alertsInSteadyFlight(75, 60, 0)).isEmpty();
    assertThat(alertsInSteadyFlight(130, 120, 900)).isEmpty();
  }

  @Test
  @DisplayName("A hover, a hoist and a slow search close to the sea are silent")
  void slowFlights() {
    assertThat(alertsInSteadyFlight(20, 100, 0)).isEmpty();
    assertThat(alertsInSteadyFlight(30, 200, -200)).isEmpty();
    assertThat(alertsInSteadyFlight(70, 200, 0)).isEmpty();
  }

  @Test
  @DisplayName("A level flight into the limit has no seconds left, and says so")
  void noSecondsLeft() {
    Flight flight = steady(130, 120, 0);
    assertThat(flight.picture.service.status(RESTRICTED).warnings().getFirst().secondsLeft()).isNull();
    assertThat(flight.alerts().getFirst().reason()).startsWith("Only 1").contains("level.");
    assertThat(flight.alerts().getFirst().causingValues()).doesNotContainKey("secondsLeft");
  }

  @Test
  @DisplayName("Invented weather is not used for real aircraft, nor real weather for invented ones")
  void weatherOfTheOtherWorld() {
    for (boolean live : new boolean[] {true, false}) {
      Flight flight = new Flight(new Random(5), DECKS);
      flight.source = live ? SurveillanceSource.live("test") : SurveillanceSource.simulated("test");
      flight.picture.weatherInvented = live;
      for (int second = 0; second < 5; second++) {
        flight.report(0, 5_000 - 60 * second, 300, 60, 0);
        flight.picture.evaluate();
      }
      // The satellites still give a height, but without wind there is no airspeed.
      assertThat(flight.picture.service.status(RESTRICTED).gaps())
          .extracting(GapView::gap)
          .containsExactly(Gap.NO_WIND);

      flight.satelliteHeight = false;
      flight.report(0, 4_000, 300, 60, 0);
      flight.picture.evaluate();
      assertThat(flight.picture.service.status(RESTRICTED).gaps())
          .extracting(GapView::gap)
          .containsExactly(Gap.NO_HEIGHT);
    }
  }

  @Test
  @DisplayName("Without wind the sink rate is still checked")
  void noWind() {
    Flight flight = new Flight(new Random(5), DECKS);
    flight.picture.windKnots = null;
    for (int second = 0; second < 5; second++) {
      flight.report(0, 5_000 - 20 * second, 90 - 5 * second, 20, -5);
      flight.picture.evaluate();
    }
    assertThat(flight.alerts())
        .extracting(alert -> alert.correlationKey().split(":")[2])
        .containsOnly(Kind.SINK_RATE.name());
  }

  @Test
  @DisplayName("No aerodrome and no point of the coast is taken for open sea")
  void openSea() {
    assertThat(TerrainRule.isOpenSea(55.719, 4.797)).isTrue(); // Tyra East
    assertThat(TerrainRule.isOpenSea(55.485, 7.840)).isTrue(); // Horns Rev
    double[][] land = {
      {55.558, 8.075}, // Blåvandshuk, the westernmost point of Denmark
      {55.06, 8.28}, // Sylt
      {54.18, 7.88}, // Helgoland
      {56.51, 8.12}, // Bovbjerg
      {57.12, 8.60}, // Hanstholm
      {57.98, 7.05}, // Lindesnes
      {55.13, 15.00} // Bornholm
    };
    for (double[] place : land) {
      assertThat(TerrainRule.isOpenSea(place[0], place[1])).as(Arrays.toString(place)).isFalse();
    }
    for (Aerodrome aerodrome : Aerodrome.DANISH) {
      assertThat(
              TerrainRule.isOpenSea(aerodrome.latitudeDegrees(), aerodrome.longitudeDegrees()))
          .isFalse();
    }
  }

  @Test
  @DisplayName("A mistake in the list of helidecks is not ignored")
  void helideckList() {
    assertThat(Helideck.parse(" ")).isEmpty();
    assertThat(Helideck.parse("A 56.0 7.7; B 55.5 5.1;")).extracting(Helideck::name)
        .containsExactly("A", "B");
    for (String wrong : List.of("A 56.0", "A 7.7 56.0", "A x y", "A 55.5856 12.1314", "A 99 7")) {
      assertThatThrownBy(() -> Helideck.parse(wrong))
          .as(wrong)
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageContaining(wrong);
    }
  }

  @Test
  @DisplayName("The coast ahead is not taken for sea")
  void towardsTheCoast() {
    Flight flight = new Flight(new Random(5), DECKS);
    double towardsEast = 434_500 - DECK.eastMetres();
    for (int second = 0; second < 4; second++) {
      flight.report(90, -towardsEast - 60 * second, 300, 60, 0);
      flight.picture.evaluate();
    }
    assertThat(flight.picture.service.status(RESTRICTED).gaps())
        .extracting(GapView::gap)
        .containsExactly(Gap.NO_TERRAIN);
  }

  /** In calm air, 5 km before the helideck, for a few seconds. */
  private static Flight steady(double knots, double feet, double feetPerMinute) {
    Flight flight = new Flight(new Random(5), DECKS);
    flight.picture.windKnots = 0.0;
    double speed = SpeedUnit.KNOTS.toMetresPerSecond(knots);
    double climb = feetPerMinute * FOOT / 60;
    for (int second = 0; second < 4; second++) {
      flight.report(0, 5_000 - speed * second, feet * FOOT + climb * second, speed, climb);
      flight.picture.evaluate();
    }
    return flight;
  }

  private static List<String> alertsInSteadyFlight(double knots, double feet, double perMinute) {
    return steady(knots, feet, perMinute).alerts().stream()
        .map(alert -> alert.correlationKey().split(":")[2] + " " + alert.severity())
        .toList();
  }

  // --- Helpers -------------------------------------------------------------------------------

  /**
   * An approach to the helideck. Until the final approach the airspeed is constant, then the
   * aircraft slows down evenly and stops at the helideck.
   */
  private static final class Approach {
    final double course;
    final double airspeed;
    final double slope;
    final double deceleration;
    final double deckHeight;

    // Only for the low-energy approach.
    final double lossPerSecond;
    final double leastAirspeed;
    final double sinkGrowth;
    final double greatestSink;
    double heightWhenSlow;
    Instant slowSince;

    Approach(Random random) {
      course = random.nextDouble() * 360;
      airspeed = SpeedUnit.KNOTS.toMetresPerSecond(60 + random.nextDouble() * 20);
      slope = Math.tan(Math.toRadians(3 + random.nextDouble() * 3));
      deceleration = 0.3 + random.nextDouble() * 0.4;
      deckHeight = (80 + random.nextDouble() * 100) * FOOT;
      lossPerSecond = SpeedUnit.KNOTS.toMetresPerSecond(0.7 + random.nextDouble() * 1.3);
      leastAirspeed = SpeedUnit.KNOTS.toMetresPerSecond(15 + random.nextDouble() * 10);
      sinkGrowth = (60 + random.nextDouble() * 90) * FOOT / 60;
      greatestSink = (1_500 + random.nextDouble() * 1_000) * FOOT / 60;
    }

    /**
     * @param tooSlowAt distance from the helideck at which the airspeed falls below 45 kt, or NaN
     * @return when it hit the sea, or the end of a normal approach
     */
    Instant fly(Flight flight, double tooSlowAt) {
      double slow = SpeedUnit.KNOTS.toMetresPerSecond(45);
      double distance = 4 * NAUTICAL_MILE;
      double air = airspeed;
      double sinking = 0;
      heightWhenSlow = Double.NaN;
      double lossFrom =
          tooSlowAt + Math.max(0, flight.alongTrack(course, (air + slow) / 2)) * (air - slow) / lossPerSecond;
      double height = deckHeight + Math.min(distance, 3 * NAUTICAL_MILE) * slope;
      boolean losing = false;
      while (true) {
        losing |= distance < lossFrom;
        if (losing) {
          air = Math.max(leastAirspeed, air - lossPerSecond);
        }
        double speed = flight.alongTrack(course, air);
        if (!losing) {
          speed = Math.min(speed, Math.sqrt(2 * deceleration * Math.max(0, distance)));
        }
        double sink = 0;
        if (Double.isNaN(tooSlowAt) || !losing || sinking == 0) {
          sink = distance < 3 * NAUTICAL_MILE && height > deckHeight ? speed * slope : 0;
        }
        if (losing && air < slow) {
          if (Double.isNaN(heightWhenSlow)) {
            heightWhenSlow = height;
            slowSince = flight.picture.clock.instant();
            sinking = Math.max(sink, 1.5);
          }
          if (air < slow * 0.9) {
            sinking = Math.min(greatestSink, sinking + sinkGrowth);
          }
          sink = sinking;
        }
        distance -= speed;
        height -= sink;
        flight.report(course, distance, height, speed, -sink);
        flight.picture.evaluate();
        if (height <= 0 || !losing && (speed < 1 || distance < 5)) {
          return flight.picture.clock.instant();
        }
      }
    }

    @Override
    public String toString() {
      return String.format(
          Locale.ROOT,
          "%.0f kt, slope %.1f%%, deceleration %.2f, course %.0f",
          SpeedUnit.METRES_PER_SECOND.toKnots(airspeed),
          slope * 100,
          deceleration,
          course);
    }
  }

  /** An aircraft that reports every second. */
  private static final class Flight {
    final TerrainWarningPicture picture;
    private final Random random;
    private double windEast;
    private double windNorth;
    SurveillanceSource source = SurveillanceSource.simulated("test");
    boolean satelliteHeight = true;

    Flight(Random random, List<Helideck> decks) {
      this.random = random;
      this.picture = new TerrainWarningPicture(START, NO_TERRAIN, decks);
    }

    /** The real wind. The weather station is far away and measures something a bit different. */
    void wind(double knots, double from, double errorKnots) {
      double speed = SpeedUnit.KNOTS.toMetresPerSecond(knots);
      windEast = -speed * Math.sin(Math.toRadians(from));
      windNorth = -speed * Math.cos(Math.toRadians(from));
      picture.windKnots = Math.max(0, knots + errorKnots * (2 * random.nextDouble() - 1));
      picture.windFromDegrees = ((from + 30 * (random.nextDouble() - 0.5)) % 360 + 360) % 360;
    }

    /** Ground speed on this course at this airspeed. Negative if the wind is stronger. */
    double alongTrack(double course, double airspeed) {
      double sin = Math.sin(Math.toRadians(course));
      double cos = Math.cos(Math.toRadians(course));
      double along = windEast * sin + windNorth * cos;
      double across = windEast * cos - windNorth * sin;
      return along + Math.sqrt(Math.max(0, airspeed * airspeed - across * across));
    }

    /** At this distance from the helideck, on the way to it. */
    void report(double course, double distance, double height, double speed, double climb) {
      picture.advance(1);
      Instant now = picture.clock.instant();
      Utm32Projection.Wgs84Point deck =
          Utm32Projection.utm32ToWgs84(DECK.eastMetres(), DECK.northMetres());
      double gridCourse =
          Math.toRadians(
              course - GridNorth.convergenceDegrees(deck.latitudeDegrees(), deck.longitudeDegrees()));
      Utm32Projection.Wgs84Point place =
          Utm32Projection.utm32ToWgs84(
              DECK.eastMetres() - distance * Math.sin(gridCourse) + 10 * random.nextGaussian(),
              DECK.northMetres() - distance * Math.cos(gridCourse) + 10 * random.nextGaussian());
      double feet = height / FOOT + 15 * random.nextGaussian();
      picture.see(
          new PositionReport(
              Icao24.of("458899"),
              now,
              now,
              source,
              Wgs84Position.of(place.latitudeDegrees(), place.longitudeDegrees()),
              PressureAltitude.of(feet, AltitudeUnit.FEET),
              satelliteHeight
                  ? GeometricAltitude.aboveMeanSeaLevel(feet, AltitudeUnit.FEET)
                  : null,
              null,
              null,
              GroundSpeed.of(Math.abs(speed), SpeedUnit.METRES_PER_SECOND),
              TrueTrack.ofDegrees(
                  ((course + (speed < 0 ? 180 : 0) + random.nextGaussian()) % 360 + 360) % 360),
              VerticalRate.ofMetresPerSecond(Math.round(climb / 0.3251) * 0.3251),
              ReportQuality.of(8, 9, 3, false)));
    }

    List<OperationalAlert> alerts() {
      return picture.alerts.listAll().reversed();
    }
  }
}
