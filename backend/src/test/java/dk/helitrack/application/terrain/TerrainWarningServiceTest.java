package dk.helitrack.application.terrain;

import static dk.helitrack.domain.release.ReleaseLabel.RESTRICTED;
import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.application.terrain.TerrainWarningService.Gap;
import dk.helitrack.application.terrain.TerrainWarningService.GapView;
import dk.helitrack.application.terrain.TerrainWarningService.Warning;
import dk.helitrack.application.terrain.TerrainWarningService.WarningState;
import dk.helitrack.domain.airpicture.GridNorth;
import dk.helitrack.domain.alert.AlertCategory;
import dk.helitrack.domain.alert.AlertSeverity;
import dk.helitrack.domain.alert.AlertState;
import dk.helitrack.domain.alert.OperationalAlert;
import dk.helitrack.domain.model.AltitudeUnit;
import dk.helitrack.domain.model.DataProvenance;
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
import dk.helitrack.domain.obstacle.WindTurbine;
import dk.helitrack.domain.release.ReleaseLabel;
import dk.helitrack.domain.terrain.TerrainGrid;
import dk.helitrack.domain.terrain.TerrainRule.Kind;
import dk.helitrack.domain.terrain.TerrainRule.Level;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.DoubleBinaryOperator;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

class TerrainWarningServiceTest {

  private static final Logger log = LoggerFactory.getLogger(TerrainWarningServiceTest.class);

  private static final Instant START = Instant.parse("2027-01-01T08:00:00Z");
  private static final ReportQuality GOOD = ReportQuality.of(8, 9, 3, false);

  /** Away from all aerodromes, in the middle of a block. */
  private static final double EAST = 545_000;

  private static final double NORTH = 6_205_000;

  private static final Utm32Projection.Utm32Point ROSKILDE =
      Utm32Projection.wgs84ToUtm32(55.5856, 12.1314);

  /** Flat land at 50 m with a ridge of 150 m, 1 km wide, from 2 km west of the centre. */
  private static TerrainGrid ridge;

  private static TerrainGrid flat;

  /** Hills like those around Roskilde, at most 15 m higher than the aerodrome. */
  private static TerrainGrid roskildeGround;

  @BeforeAll
  static void createTerrain() {
    ridge = around(EAST, NORTH, (east, north) -> Math.abs(east - EAST + 1_500) < 500 ? 150 : 50);
    flat = around(EAST, NORTH, (east, north) -> 50);
    roskildeGround =
        around(
            ROSKILDE.eastingMetres(),
            ROSKILDE.northingMetres(),
            (east, north) ->
                Math.hypot(east - ROSKILDE.eastingMetres(), north - ROSKILDE.northingMetres()) < 800
                    ? 44.5
                    : 35 + 20 * Math.sin(east / 300) * Math.cos(north / 400));
  }

  // --- "Done when" ---------------------------------------------------------------------------

  @ParameterizedTest(name = "{0} degrees at {1} kt")
  @CsvSource({"3, 120", "3, 100", "4, 90", "6, 75", "6, 60", "9, 45"})
  @DisplayName("3.4.3: normal approaches to Roskilde are silent, from every direction")
  void normalApproachIsSilent(double angle, double knots) {
    for (int direction = 0; direction < 360; direction += 30) {
      TerrainWarningPicture picture = new TerrainWarningPicture(START, roskildeGround);
      Flight flight = new Flight(picture, direction);
      double speed = SpeedUnit.KNOTS.toMetresPerSecond(knots);
      double slope = Math.tan(Math.toRadians(angle));
      double distance = 8_000;
      int watched = 0;
      while (distance > 1) {
        // A steady descent, with the speed reduced towards a hover at the end.
        double now = Math.min(speed, Math.sqrt(2 * 0.7 * distance));
        distance = Math.max(0, distance - now);
        double radians = Math.toRadians(direction);
        flight.east = ROSKILDE.eastingMetres() - distance * Math.sin(radians);
        flight.north = ROSKILDE.northingMetres() - distance * Math.cos(radians);
        flight.speed = now;
        flight.climb = distance * slope > 600 ? 0 : -now * slope;
        flight.height = 44.5 + Math.min(600, distance * slope);
        flight.report();
        assertThat(picture.evaluate()).as("%d m before the aerodrome", (int) distance).isEmpty();
        watched += picture.service.status(RESTRICTED).watched();
      }
      assertThat(watched).isGreaterThan(50);
      assertThat(picture.alerts.listAll()).isEmpty();
    }
  }

  @Test
  @DisplayName("The same approach is not silent with a hill of 100 m before the aerodrome")
  void hillBeforeTheAerodrome() {
    TerrainGrid hill =
        around(
            ROSKILDE.eastingMetres(),
            ROSKILDE.northingMetres(),
            (east, north) -> Math.abs(ROSKILDE.eastingMetres() - 1_500 - east) < 200 ? 145 : 44);
    TerrainWarningPicture picture = new TerrainWarningPicture(START, hill);
    Flight flight = new Flight(picture, 90);
    flight.east = ROSKILDE.eastingMetres() - 5_500;
    flight.north = ROSKILDE.northingMetres();
    flight.height = 44.5 + 5_500 * Math.tan(Math.toRadians(3));
    assertThat(flight.flying(100, -530).untilAlerts(2))
        .extracting(OperationalAlert::severity)
        .containsExactly(AlertSeverity.CAUTION, AlertSeverity.CRITICAL);
  }

  @Test
  @DisplayName("3.4.5: counts alerts and the time of watched flight, and no time without data")
  void countsForTheNuisanceRate() {
    TerrainWarningPicture picture = new TerrainWarningPicture(START, ridge);
    Flight flight = new Flight(picture, 90).at(-7_000, 250).flying(100, -200);
    int rounds = 0;
    while (picture.alerts.listAll().size() < 2) {
      flight.fly(1);
      rounds++;
    }
    double hours = picture.service.hoursWatched(DataProvenance.SIMULATED);
    assertThat(hours * 3_600).isBetween(rounds - 3.0, (double) rounds);
    for (Level level : Level.values()) {
      assertThat(picture.service.alertsRaised(DataProvenance.SIMULATED, Kind.TERRAIN, level))
          .isEqualTo(1);
    }
    assertThat(picture.service.alertsRaised(DataProvenance.LIVE, Kind.TERRAIN, Level.CAUTION))
        .isZero();
    assertThat(picture.service.hoursWatched(DataProvenance.LIVE)).isZero();

    // Nobody is watched any more: the reports are too old.
    picture.advance(60);
    picture.evaluate();
    picture.advance(1);
    picture.evaluate();
    assertThat(picture.service.hoursWatched(DataProvenance.SIMULATED)).isEqualTo(hours);
  }

  @Test
  @DisplayName("3.4.3, HT-TWS-01: a descent towards high ground gives a caution, then a warning")
  void descentTowardsHighGround() {
    TerrainWarningPicture picture = new TerrainWarningPicture(START, ridge);
    Flight flight = new Flight(picture, 90).at(-7_000, 250).flying(100, -200);
    List<OperationalAlert> alerts = flight.untilAlerts(2);

    OperationalAlert caution = alerts.get(0);
    OperationalAlert warning = alerts.get(1);
    assertThat(caution.severity()).isEqualTo(AlertSeverity.CAUTION);
    assertThat(warning.severity()).isEqualTo(AlertSeverity.CRITICAL);
    assertThat(alerts).allMatch(alert -> alert.category() == AlertCategory.TERRAIN);
    assertThat(secondsLeft(caution)).isBetween(35.0, 40.0);
    assertThat(secondsLeft(warning)).isBetween(15.0, 20.0);
    // The warning replaces the caution, and both times stay on record.
    assertThat(caution.state()).isEqualTo(AlertState.CLEARED);
    assertThat(caution.clearedAt()).isEqualTo(warning.raisedAt()).isAfter(caution.raisedAt());
    assertThat(warning.state()).isEqualTo(AlertState.RAISED);
    assertThat(warning.reason()).contains("Ground of 492 ft ahead");
  }

  @Test
  @DisplayName("HT-TWS-01: 600 random flights; with enough time, every warning follows a caution")
  void cautionComesFirst() {
    Random random = new Random(3);
    int afterCaution = 0;
    int atOnce = 0;
    for (int run = 0; run < 600; run++) {
      // Half of the flights begin long before any limit, the others anywhere, so also too late.
      boolean early = run % 2 == 0;
      double knots = 45 + random.nextDouble() * 110;
      double feetPerMinute = -random.nextDouble() * 1_500;
      double metresPerSecond = SpeedUnit.KNOTS.toMetresPerSecond(knots);
      double seconds = early ? 60 + random.nextDouble() * 20 : 5 + random.nextDouble() * 40;
      TerrainWarningPicture picture = new TerrainWarningPicture(START, ridge);
      Flight flight =
          new Flight(picture, 90)
              .at(
                  -2_000 - metresPerSecond * seconds,
                  // At this height when it reaches the ridge.
                  random.nextDouble() * 100 + 60 - feetPerMinute * 0.3048 / 60 * seconds)
              .flying(knots, feetPerMinute);
      for (int second = 0; second < seconds && flight.height > 50; second++) {
        flight.fly();
        picture.evaluate();
      }
      for (Kind kind : Kind.values()) {
        List<OperationalAlert> alerts =
            picture.alerts.listAll().reversed().stream()
                .filter(alert -> alert.correlationKey().contains(":" + kind + ":"))
                .toList();
        if (alerts.stream().noneMatch(alert -> alert.severity() == AlertSeverity.CRITICAL)) {
          continue;
        }
        if (alerts.getFirst().severity() == AlertSeverity.CAUTION) {
          afterCaution++;
        } else {
          atOnce++;
          assertThat(early).as("%s at %.0f kt", alerts, knots).isFalse();
        }
      }
    }
    log.info("HT-TWS-01: {} warnings after a caution, {} at once", afterCaution, atOnce);
    assertThat(afterCaution).isGreaterThan(300);
    assertThat(atOnce).isGreaterThan(20);
  }

  // --- Each kind of threat, and what is no threat --------------------------------------------

  @Test
  @DisplayName("Level flight, a take-off and a low pass over flat land are silent")
  void ordinaryFlights() {
    assertThat(alertsOf(flat, 0, 110, 60, 120, 0)).isEmpty(); // 200 ft above the ground
    assertThat(alertsOf(flat, 0, 60, 30, 90, 800)).isEmpty(); // just after take-off
    assertThat(alertsOf(flat, 0, 500, 60, 130, -1_000)).isEmpty(); // normal descent to 500 ft
    assertThat(alertsOf(ridge, -7_000, 250, 90, 100, 0)).isEmpty(); // 330 ft above the ridge
    assertThat(alertsOf(ridge, 0, 100, 30, 100, 0)).isEmpty(); // the ridge is behind
  }

  @Test
  @DisplayName("Sinking fast at low height gives a caution, then a warning, also in slow flight")
  void sinkRate() {
    for (int knots : new int[] {20, 60, 110}) {
      TerrainWarningPicture picture = new TerrainWarningPicture(START, flat);
      List<OperationalAlert> alerts =
          new Flight(picture, 90).at(0, 350).flying(knots, -1_500).untilAlerts(2);
      assertThat(alerts)
          .extracting(OperationalAlert::severity)
          .containsExactly(AlertSeverity.CAUTION, AlertSeverity.CRITICAL);
      assertThat(alerts.get(1).reason()).contains("above the ground", "sinking 1500 ft/min");
    }
  }

  @Test
  @DisplayName("A wind turbine in the path gives a warning, but not to the aircraft that hoists there")
  void windTurbine() {
    TerrainGrid nothing = new TerrainGrid(List.of());
    Utm32Projection.Wgs84Point place = Utm32Projection.utm32ToWgs84(EAST, NORTH);
    WindTurbine turbine =
        new WindTurbine(
            "570715000000012345",
            "Test Rev",
            true,
            place.latitudeDegrees(),
            place.longitudeDegrees(),
            EAST,
            NORTH,
            70,
            80,
            10.0,
            "test",
            LocalDate.of(2026, 1, 1)); // The blades reach 120 m above the sea.
    for (boolean hoisting : new boolean[] {false, true}) {
      TerrainWarningPicture picture = new TerrainWarningPicture(START, nothing, turbine);
      if (hoisting) {
        picture.hoisting.approve(
            "458899", turbine.gsrnId(), START, START.plusSeconds(3_600), "AB", "Hoist");
      }
      Flight flight = new Flight(picture, 90).at(-6_000, 100).flying(100, 0);
      for (int second = 0; second < 100; second++) {
        flight.fly();
        picture.evaluate();
      }
      List<OperationalAlert> alerts = picture.alerts.listAll().reversed();
      if (hoisting) {
        assertThat(alerts).isEmpty();
      } else {
        assertThat(alerts)
            .extracting(OperationalAlert::severity)
            .containsExactly(AlertSeverity.CAUTION, AlertSeverity.CRITICAL);
        assertThat(alerts).allMatch(alert -> alert.category() == AlertCategory.OBSTACLE);
        assertThat(alerts.get(0).reason()).contains("Wind turbine of Test Rev (570715000000012345) ahead");
      }
    }
    // Beside the rotor, and well above it.
    TerrainWarningPicture picture = new TerrainWarningPicture(START, nothing, turbine);
    new Flight(picture, 90).at(-6_000, 250).flying(100, 0).fly(100);
    Flight beside = new Flight(picture, 90).at(-1_000, 100).flying(100, 0);
    beside.north += 1_000;
    beside.address = "458898";
    beside.fly(20);
    assertThat(picture.alerts.listAll()).isEmpty();
  }

  @Test
  @DisplayName("A normal descent from 1,500 to 800 ft over hilly land is silent")
  void descentOverHills() {
    TerrainGrid hills =
        around(
            EAST, NORTH, (east, north) -> 80 + 25 * Math.sin(east / 350) * Math.cos(north / 500));
    TerrainWarningPicture picture = new TerrainWarningPicture(START, hills);
    Flight flight = new Flight(picture, 90).at(-8_000, 80 + 457).flying(120, -1_000);
    while (flight.height > 80 + 244) {
      flight.fly(1);
    }
    flight.flying(120, 0).fly(120);
    assertThat(picture.alerts.listAll()).isEmpty();
  }

  // --- From one round to the next ------------------------------------------------------------

  @Test
  @DisplayName("One wrong height raises nothing")
  void oneBadReport() {
    TerrainWarningPicture picture = new TerrainWarningPicture(START, ridge);
    Flight flight = new Flight(picture, 90).at(-7_000, 400).flying(100, 0);
    for (int second = 0; second < 30; second++) {
      flight.height = second == 20 ? 60 : 400;
      flight.fly();
      picture.evaluate();
    }
    assertThat(picture.alerts.listAll()).isEmpty();
  }

  @Test
  @DisplayName("A feed with few reports is not waited for longer than 3 s")
  void slowFeed() {
    TerrainWarningPicture picture = new TerrainWarningPicture(START, ridge);
    Flight flight = new Flight(picture, 90).at(-4_000, 120).flying(100, 0);
    flight.fly(3); // gives the filter a speed
    Flight other = new Flight(picture, 90).at(-3_500, 120).flying(100, 0);
    other.address = "458897";
    other.report();
    assertThat(picture.evaluate()).noneMatch(warning -> warning.icao24().equals("458897"));
    for (int second = 0; second < 3; second++) {
      picture.advance(1);
      picture.evaluate();
    }
    assertThat(picture.evaluate()).anyMatch(warning -> warning.icao24().equals("458897"));
  }

  @Test
  @DisplayName("An alert ends 10 s after the danger, if the position has verified integrity")
  void endsWithIntegrity() {
    TerrainWarningPicture picture = new TerrainWarningPicture(START, ridge);
    Flight flight = climbsAwayAfterWarning(picture);
    flight.fly(5);
    assertThat(picture.service.status(RESTRICTED).warnings()).hasSize(1);
    flight.fly(20);
    assertThat(picture.service.status(RESTRICTED).warnings()).isEmpty();
    assertThat(picture.alerts.listOpen()).isEmpty();
  }

  @Test
  @DisplayName("Without integrity only an operator can clear it")
  void endsWithoutIntegrity() {
    for (ReportQuality quality :
        new ReportQuality[] {ReportQuality.unknown(false), ReportQuality.of(0, 9, 3, false)}) {
      TerrainWarningPicture picture = new TerrainWarningPicture(START, ridge);
      Flight flight = climbsAwayAfterWarning(picture);
      flight.quality = quality;
      flight.fly(60);
      List<Warning> warnings = picture.service.status(RESTRICTED).warnings();
      assertThat(warnings).hasSize(1);
      assertThat(warnings.getFirst().state()).isEqualTo(WarningState.ENDED);
      assertThat(warnings.getFirst().secondsLeft()).isNull();

      picture.alerts.clear(warnings.getFirst().alertId(), picture.clock.instant());
      flight.fly(2);
      assertThat(picture.service.status(RESTRICTED).warnings()).isEmpty();
      assertThat(picture.alerts.listOpen()).isEmpty();
    }
  }

  @Test
  @DisplayName("Lost contact does not end a warning, and the gap is shown")
  void lostContact() {
    TerrainWarningPicture picture = new TerrainWarningPicture(START, ridge);
    new Flight(picture, 90).at(-7_000, 150).flying(100, 0).untilAlerts(2);
    for (int second = 0; second < 120; second++) {
      picture.advance(1);
      picture.evaluate();
    }
    assertThat(picture.service.status(RESTRICTED).warnings())
        .singleElement()
        .satisfies(
            warning -> {
              assertThat(warning.state()).isEqualTo(WarningState.NO_DATA);
              assertThat(warning.level()).isEqualTo(Level.WARNING);
              assertThat(warning.secondsLeft()).isNull();
            });
    assertThat(picture.service.status(RESTRICTED).gaps()).extracting(GapView::gap).containsExactly(Gap.TOO_OLD);
  }

  @Test
  @DisplayName("Acknowledging is kept; clearing by hand in the middle of the danger is not")
  void operatorActions() {
    TerrainWarningPicture picture = new TerrainWarningPicture(START, ridge);
    Flight flight = new Flight(picture, 90).at(-7_000, 150).flying(100, 0);
    OperationalAlert caution = flight.untilAlerts(1).getFirst();
    picture.alerts.acknowledge(caution.id(), "AB", picture.clock.instant());
    flight.fly(3);
    assertThat(picture.service.status(RESTRICTED).warnings())
        .singleElement()
        .satisfies(
            warning -> {
              assertThat(warning.alertId()).isEqualTo(caution.id());
              assertThat(warning.acknowledged()).isTrue();
            });

    picture.alerts.clear(caution.id(), picture.clock.instant());
    flight.fly(1);
    OperationalAlert again = picture.alerts.listOpen().getFirst();
    assertThat(again.id()).isNotEqualTo(caution.id());

    // Suppressing holds for the caution, but not for the warning that follows.
    picture.alerts.suppress(again.id(), "Crew is aware", picture.clock.instant());
    flight.fly(3);
    assertThat(picture.service.status(RESTRICTED).warnings()).isEmpty();
    flight.fly(20);
    assertThat(picture.service.status(RESTRICTED).warnings())
        .singleElement()
        .satisfies(
            warning -> {
              assertThat(warning.level()).isEqualTo(Level.WARNING);
              assertThat(warning.acknowledged()).isFalse();
            });
  }

  // --- Height --------------------------------------------------------------------------------

  @Test
  @DisplayName("HT-ALT-02, HT-ALT-03: the height follows the air pressure, and is never guessed")
  void heights() {
    // At 983 hPa, the aircraft is about 250 m lower than its pressure altitude says.
    TerrainWarningPicture low = new TerrainWarningPicture(START, ridge);
    low.qnh = 983.0;
    Flight flight = new Flight(low, 90).at(-7_000, 400).flying(100, 0);
    assertThat(flight.untilAlerts(1).getFirst().causingValues())
        .containsEntry("heightFrom", "PRESSURE_QNH");

    TerrainWarningPicture none = new TerrainWarningPicture(START, ridge);
    none.qnh = null;
    Flight pressureOnly = new Flight(none, 90).at(-7_000, 150).flying(100, 0);
    pressureOnly.fly(5);
    assertThat(none.service.status(RESTRICTED).watched()).isZero();
    assertThat(none.service.status(RESTRICTED).gaps()).extracting(GapView::gap).containsExactly(Gap.NO_HEIGHT);

    pressureOnly.satelliteHeight = true;
    assertThat(pressureOnly.untilAlerts(1).getFirst().causingValues())
        .containsEntry("heightFrom", "SATELLITE");
  }

  @Test
  @DisplayName("Aircraft that cannot be watched are named with the reason")
  void gaps() {
    TerrainWarningPicture picture = new TerrainWarningPicture(START, ridge);
    Flight noRate = new Flight(picture, 90).at(0, 400).flying(100, 0);
    noRate.reportsRate = false;
    noRate.fly(3);
    assertThat(picture.service.status(RESTRICTED).gaps())
        .containsExactly(
            new GapView(
                "458899",
                null,
                noRate.source.provenance(),
                ReleaseLabel.OPEN,
                Gap.NO_VERTICAL_RATE));

    Flight outside = new Flight(picture, 90).at(40_000, 400).flying(100, 0);
    outside.address = "458896";
    outside.fly(3);
    assertThat(picture.service.status(RESTRICTED).gaps()).extracting(GapView::gap).contains(Gap.NO_TERRAIN);

    Flight parked = new Flight(picture, 90).at(0, 50).flying(0, 0);
    parked.address = "458895";
    parked.quality = ReportQuality.unknown(true);
    parked.fly(3);
    assertThat(picture.service.status(RESTRICTED).gaps())
        .extracting(GapView::icao24)
        .doesNotContain("458895");
  }

  @Test
  @DisplayName("1,000 aircraft are judged in a fraction of a second")
  void thousandAircraft() {
    TerrainWarningPicture picture = new TerrainWarningPicture(START, ridge);
    Random random = new Random(4);
    List<Flight> flights = new ArrayList<>();
    for (int number = 0; number < 1_000; number++) {
      Flight flight = new Flight(picture, random.nextDouble() * 360);
      flight.address = String.format("%06X", 0x450000 + number);
      flight.at(random.nextDouble() * 20_000 - 10_000, 100 + random.nextDouble() * 400);
      flight.north += random.nextDouble() * 20_000 - 10_000;
      flights.add(flight.flying(40 + random.nextDouble() * 110, random.nextGaussian() * 400));
    }
    List<Double> milliseconds = new ArrayList<>();
    for (int round = 0; round < 12; round++) {
      for (Flight flight : flights) {
        flight.fly();
        picture.advance(-1); // All of them report in the same second.
      }
      picture.advance(1);
      long start = System.nanoTime();
      picture.evaluate();
      milliseconds.add((System.nanoTime() - start) / 1e6);
    }
    List<Double> sorted = milliseconds.subList(4, 12).stream().sorted().toList();
    log.info(
        "3.4.3: 1,000 aircraft, one round: median {} ms, longest {} ms",
        sorted.get(4).intValue(),
        sorted.get(7).intValue());
    assertThat(picture.service.status(RESTRICTED).watched()).isGreaterThan(900);
    assertThat(sorted.get(4)).isLessThan(500);
  }

  // --- Helpers -------------------------------------------------------------------------------

  private static Flight climbsAwayAfterWarning(TerrainWarningPicture picture) {
    Flight flight = new Flight(picture, 90).at(-7_000, 150).flying(100, 0);
    flight.untilAlerts(2);
    return flight.flying(100, 1_500);
  }

  private static List<OperationalAlert> alertsOf(
      TerrainGrid terrain,
      double eastOfCentre,
      double height,
      int seconds,
      double knots,
      double feetPerMinute) {
    TerrainWarningPicture picture = new TerrainWarningPicture(START, terrain);
    new Flight(picture, 90)
        .at(eastOfCentre, height)
        .flying(knots, feetPerMinute)
        .fly(seconds);
    return picture.alerts.listAll();
  }

  private static double secondsLeft(OperationalAlert alert) {
    return Double.parseDouble(alert.causingValues().get("secondsLeft"));
  }

  private static TerrainGrid around(
      double east, double north, DoubleBinaryOperator height) {
    Utm32Projection.Wgs84Point place = Utm32Projection.utm32ToWgs84(east, north);
    return TerrainWarningPicture.terrain(
        place.latitudeDegrees(), place.longitudeDegrees(), 1, height);
  }

  /** One aircraft with ordinary ADS-B: errors of 10 m, 15 ft, 1 kt, 1 degree and 64 ft/min. */
  private static final class Flight {
    private final TerrainWarningPicture picture;
    private final Random random = new Random(20270101);
    private final double gridTrack;
    private String address = "458899";
    private final SurveillanceSource source = SurveillanceSource.simulated("test");
    private ReportQuality quality = GOOD;
    private boolean satelliteHeight;
    private boolean reportsRate = true;
    private double east = EAST;
    private double north = NORTH;
    private double height;
    private double speed;
    private double climb;

    Flight(TerrainWarningPicture picture, double gridTrack) {
      this.picture = picture;
      this.gridTrack = gridTrack;
    }

    Flight at(double eastOfCentre, double height) {
      this.east = EAST + eastOfCentre;
      this.height = height;
      return this;
    }

    Flight flying(double knots, double feetPerMinute) {
      speed = SpeedUnit.KNOTS.toMetresPerSecond(knots);
      climb = feetPerMinute * 0.3048 / 60;
      return this;
    }

    void fly() {
      east += speed * Math.sin(Math.toRadians(gridTrack));
      north += speed * Math.cos(Math.toRadians(gridTrack));
      height += climb;
      report();
    }

    void fly(int seconds) {
      for (int second = 0; second < seconds; second++) {
        fly();
        picture.evaluate();
      }
    }

    /** Flies until so many alerts were raised, and returns them in order. */
    List<OperationalAlert> untilAlerts(int count) {
      for (int second = 0; second < 300; second++) {
        fly();
        picture.evaluate();
        if (picture.alerts.listAll().size() >= count) {
          return new ArrayList<>(picture.alerts.listAll().reversed());
        }
      }
      throw new AssertionError("Only these alerts: " + picture.alerts.listAll());
    }

    void report() {
      picture.advance(1);
      Instant now = picture.clock.instant();
      Utm32Projection.Wgs84Point place =
          Utm32Projection.utm32ToWgs84(
              east + 10 * random.nextGaussian(), north + 10 * random.nextGaussian());
      double track =
          gridTrack
              + GridNorth.convergenceDegrees(place.latitudeDegrees(), place.longitudeDegrees())
              + random.nextGaussian();
      double feet = height / 0.3048 + 15 * random.nextGaussian();
      picture.see(
          new PositionReport(
              Icao24.of(address),
              now,
              now,
              source,
              Wgs84Position.of(place.latitudeDegrees(), place.longitudeDegrees()),
              PressureAltitude.of(Math.round(feet / 25) * 25, AltitudeUnit.FEET),
              satelliteHeight
                  ? GeometricAltitude.aboveMeanSeaLevel(feet, AltitudeUnit.FEET)
                  : null,
              null,
              null,
              GroundSpeed.of(
                  Math.max(0, SpeedUnit.METRES_PER_SECOND.toKnots(speed) + random.nextGaussian()),
                  SpeedUnit.KNOTS),
              TrueTrack.ofDegrees((track + 360) % 360),
              reportsRate
                  ? VerticalRate.ofFeetPerMinute(
                      64 * Math.round(climb / 0.3048 * 60 / 64 + 0.5 * random.nextGaussian()))
                  : null,
              quality));
    }
  }
}
