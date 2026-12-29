package dk.helitrack.adapter.in.simulator;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Verifies Sub-Task 1.4.2 (Danish scenarios) and requirement HT-SIM-03: loads all five canonical
 * Danish scenarios (at least two offshore, all using invented {@code SIM*} callsigns) and runs
 * every single one for 30 simulated minutes without breaching any helicopter performance limit.
 */
class DanishScenariosTest {

  private static final Logger log = LoggerFactory.getLogger(DanishScenariosTest.class);

  private static final Instant START_TIME = Instant.parse("2026-12-29T07:00:00Z");
  private static final Duration FIXED_STEP = Duration.ofSeconds(1);
  private static final int THIRTY_MINUTES_IN_SECONDS = 30 * 60; // 1,800 ticks

  private final HelicopterKinematicsEngine kinematicsEngine = new HelicopterKinematicsEngine();

  @Test
  void catalogProvidesFiveDanishScenariosWithAtLeastTwoOffshoreAndInventedCallsigns()
      throws Exception {
    List<ScenarioDefinition> scenarios = DanishScenarioCatalog.loadAll();

    assertThat(scenarios).hasSize(5);
    assertThat(scenarios)
        .extracting(ScenarioDefinition::scenarioId)
        .containsExactly(
            DanishScenarioCatalog.SCENARIO_ROSKILDE_CIRCUITS,
            DanishScenarioCatalog.SCENARIO_AIR_AMBULANCE_CALL,
            DanishScenarioCatalog.SCENARIO_ESBJERG_TYRA_SHUTTLE,
            DanishScenarioCatalog.SCENARIO_HORNS_REV_HOIST,
            DanishScenarioCatalog.SCENARIO_RESCUE_LAUNCH);

    long offshoreCount = scenarios.stream().filter(ScenarioDefinition::offshore).count();
    assertThat(offshoreCount).as("HT-SIM-03 requires at least 2 offshore scenarios").isGreaterThanOrEqualTo(2);

    for (ScenarioDefinition scenario : scenarios) {
      for (ScenarioFlightPlan flight : scenario.flights()) {
        assertThat(flight.callsign().value()).startsWith("SIM");
        assertThat(flight.icao24().isDanishAllocation()).isTrue();
      }
    }
  }

  @Test
  void allFiveDanishScenariosRunFor30SimulatedMinutesWithinAllPerformanceLimits() throws Exception {
    List<ScenarioDefinition> scenarios = DanishScenarioCatalog.loadAll();

    for (ScenarioDefinition scenario : scenarios) {
      ScenarioSimulationRunner runner =
          new ScenarioSimulationRunner(scenario, kinematicsEngine, START_TIME);

      Map<String, HelicopterKinematicState> previousStates = new HashMap<>();
      Map<String, Boolean> observedHover = new HashMap<>();
      Map<String, Double> maxDistanceFromStartNm = new HashMap<>();
      int maxLoopsObserved = 0;

      for (int second = 1; second <= THIRTY_MINUTES_IN_SECONDS; second++) {
        ScenarioSimulationRunner.ScenarioStepSnapshot snapshot = runner.step(FIXED_STEP);
        assertThat(snapshot.time()).isEqualTo(START_TIME.plusSeconds(second));

        for (ScenarioSimulationRunner.SimulatedFlightSample sample : snapshot.flights()) {
          ScenarioFlightPlan plan = sample.flightPlan();
          HelicopterPerformanceProfile profile = plan.profile();
          HelicopterKinematicState state = sample.state();
          String key = plan.callsign().value();

          // 1. Strict performance envelope checks on every tick of the 30-minute run.
          assertThat(state.trueAirspeedKnots())
              .as("%s airspeed at t=%ds", key, second)
              .isBetween(0.0, profile.maxAirspeedKnots() + 1e-6);
          assertThat(state.verticalSpeedFpm())
              .as("%s vertical speed at t=%ds", key, second)
              .isBetween(-profile.maxDescentRateFpm() - 1e-6, profile.maxClimbRateFpm() + 1e-6);
          assertThat(Math.abs(state.turnRateDegPerSec()))
              .as("%s turn rate at t=%ds", key, second)
              .isLessThanOrEqualTo(profile.maxTurnRateDegPerSec() + 1e-6);
          assertThat(state.altitudeMsl().inFeet())
              .as("%s altitude at t=%ds", key, second)
              .isBetween(profile.minAltitudeFeet() - 1e-6, profile.serviceCeilingFeet() + 1e-6);

          HelicopterKinematicState prev = previousStates.get(key);
          if (prev != null && sample.departed()) {
            double deltaTas = state.trueAirspeedKnots() - prev.trueAirspeedKnots();
            // When transitioning into or out of earth-fixed hover in wind, airspeed aligns with wind;
            // during forward flight, airspeed acceleration must stay within profile bounds.
            if (!state.hovering() && !prev.hovering() && !prev.onGround()) {
              assertThat(deltaTas)
                  .as("%s accel at t=%ds", key, second)
                  .isLessThanOrEqualTo(profile.maxAccelerationKnotsPerSec() + 1e-6);
              assertThat(-deltaTas)
                  .as("%s decel at t=%ds", key, second)
                  .isLessThanOrEqualTo(profile.maxDecelerationKnotsPerSec() + 1e-6);
            }
          }
          previousStates.put(key, state);

          if (state.hovering()) {
            observedHover.put(key, true);
          }
          double distNm =
              Wgs84Geodesy.distanceNauticalMiles(plan.initialPosition(), state.position());
          maxDistanceFromStartNm.merge(key, distNm, Math::max);
          maxLoopsObserved = Math.max(maxLoopsObserved, sample.completedLoops());
        }
      }

      log.info(
          "1.4.2 Scenario '{}' ran 30 simulated minutes cleanly -> maxDistancesNm={}, hovered={}, loops={}",
          scenario.scenarioId(),
          maxDistanceFromStartNm,
          observedHover.keySet(),
          maxLoopsObserved);

      // Verify scenario-specific operational milestones actually occurred during the 30-minute run.
      switch (scenario.scenarioId()) {
        case DanishScenarioCatalog.SCENARIO_ROSKILDE_CIRCUITS -> {
          assertThat(maxLoopsObserved)
              .as("Roskilde circuits should complete multiple full circuits in 30 min")
              .isGreaterThanOrEqualTo(3);
          assertThat(observedHover).containsKey("SIMR44A");
        }
        case DanishScenarioCatalog.SCENARIO_AIR_AMBULANCE_CALL -> {
          assertThat(maxDistanceFromStartNm.get("SIMMED1")).isGreaterThan(30.0);
          assertThat(observedHover).containsKey("SIMMED1");
        }
        case DanishScenarioCatalog.SCENARIO_ESBJERG_TYRA_SHUTTLE -> {
          assertThat(maxDistanceFromStartNm.get("SIMSHU1")).isGreaterThan(55.0);
          assertThat(maxDistanceFromStartNm.get("SIMSHU2")).isGreaterThan(45.0);
        }
        case DanishScenarioCatalog.SCENARIO_HORNS_REV_HOIST -> {
          assertThat(maxDistanceFromStartNm.get("SIMWND1")).isGreaterThan(20.0);
          assertThat(observedHover).containsKey("SIMWND1");
        }
        case DanishScenarioCatalog.SCENARIO_RESCUE_LAUNCH -> {
          assertThat(maxDistanceFromStartNm.get("SIMSAR1")).isGreaterThan(25.0);
          assertThat(observedHover).containsKey("SIMSAR1");
        }
        default -> throw new AssertionError("Unexpected scenario: " + scenario.scenarioId());
      }
    }
  }
}
