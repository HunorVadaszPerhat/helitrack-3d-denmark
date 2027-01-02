package dk.helitrack.adapter.in.simulator;

import static dk.helitrack.domain.release.ReleaseLabel.RESTRICTED;
import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.adapter.in.opensky.GeoBoundingBox;
import dk.helitrack.adapter.in.opensky.OpenSkyStateObservation;
import dk.helitrack.adapter.in.opensky.OpenSkyStateVectorMapper;
import dk.helitrack.application.interference.InterferenceService;
import dk.helitrack.application.traffic.InMemoryTrackStore;
import dk.helitrack.domain.interference.InterferenceArea;
import dk.helitrack.domain.interference.InterferenceArea.Suspicion;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.RejectionCounter;
import dk.helitrack.domain.model.SurveillanceSource;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Sub-Task 3.3.4, "done when": injected interference near Bornholm is flagged within 60 s, and the
 * clean scenarios flag nothing. Runs simulator, track store and monitor together.
 */
class InterferenceScenarioTest {

  private static final Instant START = Instant.parse("2027-01-01T08:00:00Z");
  private static final GeoBoundingBox DENMARK_AND_NORTH_SEA =
      new GeoBoundingBox(53.0, 58.0, 4.0, 15.3);

  /** Simulator, track store and monitor; advanced in steps like in the running application. */
  private static final class Picture {
    private final MutableTestClock wallClock = new MutableTestClock(START);
    private final MutableTestClock simulatedClock = new MutableTestClock(START);
    private final InMemoryTrackStore store = new InMemoryTrackStore(wallClock);
    private final InterferenceService service = new InterferenceService(store, wallClock);
    private final SimulatedOpenSkyStateClient client;
    private final int speed;

    Picture(List<ScenarioDefinition> scenarios, long seed, int speed) {
      this.speed = speed;
      this.client =
          new SimulatedOpenSkyStateClient(
              scenarios,
              new SensorModel(SensorModelProperties.defaults(), new Random(seed)),
              new OpenSkyStateVectorMapper(
                  SurveillanceSource.simulated("helitrack-simulator"),
                  new RejectionCounter(),
                  new SimpleMeterRegistry()),
              simulatedClock,
              DENMARK_AND_NORTH_SEA);
    }

    List<InterferenceArea> nextSecond() {
      wallClock.advance(Duration.ofSeconds(1));
      simulatedClock.advance(Duration.ofSeconds(speed));
      for (OpenSkyStateObservation o : client.fetchStates(DENMARK_AND_NORTH_SEA).observations()) {
        store.upsert(o.report(), null);
      }
      service.update();
      return service.status(RESTRICTED).areas();
    }
  }

  @ParameterizedTest
  @ValueSource(longs = {1, 2, 3, 20261229})
  @DisplayName("S5: interference near Bornholm is flagged within 60 s, and not before it starts")
  void interferenceIsFlaggedWithinAMinute(long seed) throws Exception {
    ScenarioDefinition scenario =
        DanishScenarioCatalog.loadById(DanishScenarioCatalog.SCENARIO_BORNHOLM_INTERFERENCE);
    int start = scenario.interference().startSeconds();
    int end = start + scenario.interference().durationSeconds();
    Picture picture = new Picture(List.of(scenario), seed, 1);

    int flaggedAt = 0;
    boolean sawSpoofing = false;
    for (int second = 1; second <= end + 360; second++) {
      List<InterferenceArea> areas = picture.nextSecond();
      if (flaggedAt == 0 && !areas.isEmpty()) {
        flaggedAt = second;
      }
      for (InterferenceArea area : areas) {
        sawSpoofing |= area.suspicion() == Suspicion.SPOOFING;
        assertThat(area.provenance()).isEqualTo(DataProvenance.SIMULATED);
        assertThat(area.cell().south()).isBetween(54.5, 55.5);
        assertThat(area.cell().west()).isBetween(14.0, 15.5);
      }
    }

    assertThat(flaggedAt).isBetween(start + 1, start + 60);
    assertThat(sawSpoofing).isTrue();
    assertThat(picture.service.status(RESTRICTED).areas()).as("over after the interference").isEmpty();
  }

  @ParameterizedTest
  @ValueSource(longs = {1, 2, 3, 20261229})
  @DisplayName("3.3.4: an hour of clean traffic flags nothing, also at ten times the speed")
  void cleanScenariosFlagNothing(long seed) throws Exception {
    List<ScenarioDefinition> clean = new ArrayList<>(DanishScenarioCatalog.loadAll());
    clean.add(bornholmWithoutInterference());
    for (int speed : new int[] {1, 10}) {
      Picture picture = new Picture(clean, seed, speed);
      for (int second = 1; second <= 3_600 / speed; second++) {
        assertThat(picture.nextSecond()).isEmpty();
      }
      assertThat(picture.store.findAll(RESTRICTED)).hasSizeGreaterThan(5);
    }
  }

  @Test
  void interferenceIsAlsoFoundAtTenTimesTheSpeed() throws Exception {
    Picture picture =
        new Picture(
            List.of(
                DanishScenarioCatalog.loadById(
                    DanishScenarioCatalog.SCENARIO_BORNHOLM_INTERFERENCE)),
            1,
            10);
    for (int second = 1; second <= 30; second++) {
      picture.nextSecond();
    }
    assertThat(picture.service.status(RESTRICTED).areas()).isNotEmpty();
  }

  /** Same flights and the same good integrity, but the interference comes too late to matter. */
  private static ScenarioDefinition bornholmWithoutInterference() throws Exception {
    ScenarioDefinition s =
        DanishScenarioCatalog.loadById(DanishScenarioCatalog.SCENARIO_BORNHOLM_INTERFERENCE);
    ScenarioInterference i = s.interference();
    return new ScenarioDefinition(
        s.scenarioId(),
        s.name(),
        s.description(),
        s.offshore(),
        s.wind(),
        s.flights(),
        new ScenarioInterference(
            i.centre(),
            i.radiusNm(),
            1_000_000,
            i.durationSeconds(),
            i.spoofed(),
            i.jumpNorthNm(),
            i.jumpEastNm()));
  }
}
