package dk.helitrack.adapter.in.simulator;

import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.adapter.in.opensky.GeoBoundingBox;
import dk.helitrack.adapter.in.opensky.OpenSkyStateObservation;
import dk.helitrack.adapter.in.opensky.OpenSkyStateVectorMapper;
import dk.helitrack.application.terrain.TerrainWarningPicture;
import dk.helitrack.application.terrain.TerrainWarningService.Warning;
import dk.helitrack.application.terrain.TerrainWarningService.WarningState;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.RejectionCounter;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.obstacle.Utm32Projection;
import dk.helitrack.domain.terrain.TerrainGrid;
import dk.helitrack.domain.terrain.TerrainRule.Kind;
import dk.helitrack.domain.terrain.TerrainRule.Level;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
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
  private static final GeoBoundingBox DENMARK = new GeoBoundingBox(54.0, 58.0, 7.0, 15.3);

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
    assertThat(picture.service.status().warnings())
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
      watched += picture.service.status().watched();
    }
    assertThat(watched).isGreaterThan(3_000);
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
    return new SimulatedOpenSkyStateClient(
        List.of(DanishScenarioCatalog.loadById(scenario)),
        new SensorModel(SensorModelProperties.defaults(), new Random(seed)),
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
