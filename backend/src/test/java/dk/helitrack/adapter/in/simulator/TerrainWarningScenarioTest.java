package dk.helitrack.adapter.in.simulator;

import static dk.helitrack.domain.release.ReleaseLabel.RESTRICTED;
import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.adapter.in.opensky.GeoBoundingBox;
import dk.helitrack.adapter.in.opensky.OpenSkyStateObservation;
import dk.helitrack.adapter.in.opensky.OpenSkyStateVectorMapper;
import dk.helitrack.application.terrain.TerrainWarningPicture;
import dk.helitrack.application.terrain.TerrainWarningService.Warning;
import dk.helitrack.application.terrain.TerrainWarningService.WarningState;
import dk.helitrack.application.traffic.TrackedAircraft;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.RejectionCounter;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.obstacle.Utm32Projection;
import dk.helitrack.domain.terrain.Helideck;
import dk.helitrack.domain.terrain.TerrainGrid;
import dk.helitrack.domain.terrain.TerrainRule.Kind;
import dk.helitrack.domain.terrain.TerrainRule.Level;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Sub-Task 3.4.3, "done when", from the simulator to the alerts. The real terrain may not be in the
 * repository, so the ground here is made up: only the height of the top and of the aerodrome are
 * real.
 */
class TerrainWarningScenarioTest {

  private static final Instant START = Instant.parse("2027-01-01T08:00:00Z");
  private static final GeoBoundingBox DENMARK = new GeoBoundingBox(54.0, 58.0, 3.0, 15.3);

  /** The coast, and a receiver on Tyra East, 200 km out. */
  private static final SensorModelProperties WITH_PLATFORM =
      SensorModelProperties.defaults()
          .withReceivers(
              List.of(
                  new ReceiverSite("esbjerg", 55.5259, 8.5534, 100),
                  new ReceiverSite("tyra-east", 55.7190, 4.7970, 150)));

  @ParameterizedTest
  @ValueSource(longs = {1, 2, 3, 20261229})
  @DisplayName("3.4.3: a descent towards high ground gives a caution, then a warning")
  void descentTowardsHighGround(long seed) throws Exception {
    Utm32Projection.Utm32Point top = Utm32Projection.wgs84ToUtm32(55.9767, 9.8300);
    TerrainGrid terrain =
        TerrainWarningPicture.terrain(
            55.9767,
            9.8300,
            1,
            (east, north) -> {
              double distance =
                  Math.hypot(east - top.eastingMetres(), north - top.northingMetres());
              return 70 + 101 * Math.exp(-Math.pow(distance / 900, 2));
            });
    TerrainWarningPicture picture = new TerrainWarningPicture(START, terrain);
    SimulatedOpenSkyStateClient client =
        client(picture, DanishScenarioCatalog.SCENARIO_HIGH_GROUND_DESCENT, seed);

    List<Warning> raised = new ArrayList<>();
    for (int second = 1; second <= 240; second++) {
      for (Warning warning : next(picture, client)) {
        if (raised.stream().noneMatch(old -> old.alertId().equals(warning.alertId()))) {
          raised.add(warning);
        }
      }
    }
    assertThat(raised).allMatch(warning -> warning.provenance() == DataProvenance.SIMULATED);
    List<Warning> highGround = raised.stream().filter(w -> w.kind() == Kind.TERRAIN).toList();
    assertThat(highGround).extracting(Warning::level).containsExactly(Level.CAUTION, Level.WARNING);
    assertThat(highGround.get(0).secondsLeft()).isBetween(30.0, 40.0);
    assertThat(highGround.get(1).secondsLeft()).isBetween(12.0, 20.0);
    // The simulator descends at 1,200 ft/min to 200 ft above the ground, which is too fast as well.
    assertThat(raised)
        .filteredOn(warning -> warning.kind() == Kind.SINK_RATE)
        .extracting(Warning::level)
        .containsExactly(Level.CAUTION, Level.WARNING);
    // It climbed away. But it reports no integrity, so an operator has to clear the warnings.
    assertThat(picture.service.status(RESTRICTED).warnings())
        .hasSize(2)
        .allMatch(warning -> warning.state() == WarningState.ENDED);
  }

  @ParameterizedTest
  @ValueSource(longs = {1, 2, 3, 20261229})
  @DisplayName("3.4.3: an hour of training circuits at Roskilde is silent")
  void circuitsAtRoskilde(long seed) throws Exception {
    TerrainGrid terrain = TerrainWarningPicture.terrain(55.5856, 12.1314, 1, RoskildeGround::height);
    TerrainWarningPicture picture = new TerrainWarningPicture(START, terrain);
    SimulatedOpenSkyStateClient client =
        client(picture, DanishScenarioCatalog.SCENARIO_ROSKILDE_CIRCUITS, seed);
    int watched = 0;
    for (int second = 1; second <= 3_600; second++) {
      assertThat(next(picture, client)).isEmpty();
      watched += picture.service.status(RESTRICTED).watched();
    }
    assertThat(watched).isGreaterThan(3_000);
  }

  @ParameterizedTest
  @ValueSource(longs = {1, 2, 3, 20261229})
  @DisplayName("3.4.4: the normal platform approach is silent, the low-energy one alerts in time")
  void platformApproaches(long seed) throws Exception {
    TerrainWarningPicture picture =
        new TerrainWarningPicture(
            START, new TerrainGrid(List.of()), Helideck.parse("SIM-DECK 56.00 7.70"));
    picture.windFromDegrees = 275; // The weather station does not measure exactly the same.
    picture.windKnots = 18.0;
    SimulatedOpenSkyStateClient client =
        client(picture, DanishScenarioCatalog.SCENARIO_PLATFORM_APPROACHES, seed);
    Instant firstAlert = null;
    Instant impact = null;
    for (int second = 1; second <= 900; second++) {
      List<Warning> warnings = next(picture, client);
      assertThat(warnings).allMatch(warning -> warning.callsign().equals("SIMOFF2"));
      if (firstAlert == null && !warnings.isEmpty()) {
        assertThat(warnings.getFirst().level()).isEqualTo(Level.CAUTION);
        firstAlert = picture.clock.instant();
      }
      // Receivers on the coast lose it shortly before. The last report tells when it gets there.
      for (TrackedAircraft tracked : picture.store.findAll(RESTRICTED)) {
        PositionReport report = tracked.trackState().latestReport();
        double sink = -report.verticalRate().inFeetPerMinute();
        if (sink > 1_000) {
          double seconds = report.pressureAltitude().inFeet() / sink * 60;
          impact = report.timeOfApplicability().plusMillis(Math.round(seconds * 1_000));
        }
      }
    }
    assertThat(firstAlert).isNotNull();
    // Nobody has seen how it ended, so the warnings must still be there.
    assertThat(picture.service.status(RESTRICTED).warnings())
        .isNotEmpty()
        .allMatch(warning -> warning.state() == WarningState.NO_DATA);
    assertThat(Duration.between(firstAlert, impact)).isGreaterThanOrEqualTo(Duration.ofSeconds(10));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        DanishScenarioCatalog.SCENARIO_ESBJERG_TYRA_SHUTTLE,
        DanishScenarioCatalog.SCENARIO_HORNS_REV_HOIST
      })
  @DisplayName("3.4.4: the built-in offshore flights are silent")
  void builtInOffshoreFlights(String scenario) throws Exception {
    TerrainWarningPicture picture =
        new TerrainWarningPicture(START, new TerrainGrid(List.of()));
    picture.windFromDegrees = 280;
    picture.windKnots = 22.0;
    SimulatedOpenSkyStateClient client = client(picture, scenario, 1, WITH_PLATFORM);
    int watched = 0;
    for (int second = 1; second <= 4_500; second++) {
      assertThat(next(picture, client)).isEmpty();
      watched += picture.service.status(RESTRICTED).watched();
    }
    assertThat(watched).isGreaterThan(300);
  }

  /** Low hills around the aerodrome, never higher than it by more than 15 m. */
  private static final class RoskildeGround {
    static double height(double east, double north) {
      double hills = 38 + 9 * Math.sin(east / 400) * Math.cos(north / 500);
      Utm32Projection.Utm32Point pad = Utm32Projection.wgs84ToUtm32(55.5856, 12.1314);
      double distance = Math.hypot(east - pad.eastingMetres(), north - pad.northingMetres());
      return distance < 1_000 ? 44.5 : hills;
    }
  }

  private static SimulatedOpenSkyStateClient client(
      TerrainWarningPicture picture, String scenario, long seed) throws Exception {
    return client(picture, scenario, seed, SensorModelProperties.defaults());
  }

  private static SimulatedOpenSkyStateClient client(
      TerrainWarningPicture picture, String scenario, long seed, SensorModelProperties sensors)
      throws Exception {
    return new SimulatedOpenSkyStateClient(
        List.of(DanishScenarioCatalog.loadById(scenario)),
        new SensorModel(sensors, new Random(seed)),
        new OpenSkyStateVectorMapper(
            SurveillanceSource.simulated("helitrack-simulator"),
            new RejectionCounter(),
            new SimpleMeterRegistry()),
        picture.clock,
        DENMARK);
  }

  private static List<Warning> next(
      TerrainWarningPicture picture, SimulatedOpenSkyStateClient client) {
    picture.advance(1);
    for (OpenSkyStateObservation observation : client.fetchStates(DENMARK).observations()) {
      picture.see(observation.report());
    }
    return picture.evaluate();
  }
}
