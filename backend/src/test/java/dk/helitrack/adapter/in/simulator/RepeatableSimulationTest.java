package dk.helitrack.adapter.in.simulator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dk.helitrack.adapter.in.opensky.GeoBoundingBox;
import dk.helitrack.adapter.in.opensky.OpenSkyPollResult;
import dk.helitrack.adapter.in.opensky.OpenSkyStateVectorMapper;
import dk.helitrack.domain.model.RejectionCounter;
import dk.helitrack.domain.model.SurveillanceSource;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.random.RandomGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Verifies Sub-Task 1.4.4 (Repeatable time and chance) and requirement HT-SIM-01:
 *
 * <ul>
 *   <li>Identical scenario, seed, and start time produce byte-identical serialized output twice.
 *   <li>Different seeds diverge under the same scenario and start time.
 *   <li>Injectable {@link SimulationClock} supports 1× to 60× speed acceleration without changing
 *       simulation determinism.
 * </ul>
 */
class RepeatableSimulationTest {

  private static final Logger log = LoggerFactory.getLogger(RepeatableSimulationTest.class);

  private static final Instant FIXED_START = Instant.parse("2026-12-29T08:00:00Z");
  private static final long SEED_A = 20261229L;
  private static final long SEED_B = 987654321L;
  private static final GeoBoundingBox NORTH_SEA_AND_DENMARK =
      new GeoBoundingBox(53.0, 58.0, 4.0, 15.3);

  private static final JsonMapper CANONICAL_JSON =
      JsonMapper.builder().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).build();

  @Test
  void sameSeedScenarioAndStartTimeProduceByteIdenticalOutputTwice() throws Exception {
    byte[] firstRun = recordSimulationBytes(SEED_A, FIXED_START, 1.0, Duration.ofSeconds(15), 120);
    byte[] secondRun = recordSimulationBytes(SEED_A, FIXED_START, 1.0, Duration.ofSeconds(15), 120);

    String shaFirst = sha256Hex(firstRun);
    String shaSecond = sha256Hex(secondRun);
    log.info(
        "HT-SIM-01 repeatability check: 120 polls across all 5 scenarios = {} bytes, SHA-256={}",
        firstRun.length,
        shaFirst);

    assertThat(firstRun.length).isGreaterThan(10_000);
    assertThat(secondRun).isEqualTo(firstRun);
    assertThat(shaSecond).isEqualTo(shaFirst);
  }

  @Test
  void differentSeedProducesDifferentOutputBytes() throws Exception {
    byte[] runA = recordSimulationBytes(SEED_A, FIXED_START, 1.0, Duration.ofSeconds(15), 40);
    byte[] runB = recordSimulationBytes(SEED_B, FIXED_START, 1.0, Duration.ofSeconds(15), 40);

    assertThat(runA).isNotEqualTo(runB);
  }

  @Test
  void sameSeedAt1xAnd60xSpeedProducesByteIdenticalOutput() throws Exception {
    // 30 polls: at 1x advance 60 real seconds per poll -> 30 simulated minutes;
    // at 60x advance 1 real second per poll -> exact same 30 simulated minutes.
    byte[] at1x = recordSimulationBytes(SEED_A, FIXED_START, 1.0, Duration.ofSeconds(60), 30);
    byte[] at60x = recordSimulationBytes(SEED_A, FIXED_START, 60.0, Duration.ofSeconds(1), 30);

    assertThat(at60x).isEqualTo(at1x);
  }

  @Test
  void scaledWallClockAcceleratesFrom1xTo60xAndRebasesSmoothlyOnSpeedChange() {
    MutableTestClock wall = new MutableTestClock(Instant.parse("2026-12-29T12:00:00Z"));
    SimulationClock simClock = SimulationClock.scaled(FIXED_START, 60.0, wall);

    assertThat(simClock.now()).isEqualTo(FIXED_START);
    assertThat(simClock.speedMultiplier()).isEqualTo(60.0);

    // 10 real seconds at 60x = 600 simulated seconds (10 minutes).
    wall.advance(Duration.ofSeconds(10));
    assertThat(simClock.now()).isEqualTo(FIXED_START.plusSeconds(600));

    // Drop speed to 10x: no discontinuity at the moment of change.
    simClock.setSpeedMultiplier(10.0);
    assertThat(simClock.now()).isEqualTo(FIXED_START.plusSeconds(600));
    wall.advance(Duration.ofSeconds(6));
    assertThat(simClock.now()).isEqualTo(FIXED_START.plusSeconds(660));

    // Drop speed to 1x (real time).
    simClock.setSpeedMultiplier(1.0);
    wall.advance(Duration.ofSeconds(5));
    assertThat(simClock.now()).isEqualTo(FIXED_START.plusSeconds(665));
    assertThat(simClock.asClock().instant()).isEqualTo(FIXED_START.plusSeconds(665));
  }

  @Test
  void boundarySpeedMultipliers1xAnd60xAreAccepted() {
    SimulationClock minClock = SimulationClock.manual(FIXED_START, 1.0);
    SimulationClock maxClock = SimulationClock.manual(FIXED_START, 60.0);

    minClock.advanceReal(Duration.ofSeconds(10));
    maxClock.advanceReal(Duration.ofSeconds(10));

    assertThat(minClock.now()).isEqualTo(FIXED_START.plusSeconds(10));
    assertThat(maxClock.now()).isEqualTo(FIXED_START.plusSeconds(600));
  }

  @ParameterizedTest
  @ValueSource(doubles = {-1.0, 0.0, 0.5, 0.999, 60.001, 120.0, Double.NaN, Double.POSITIVE_INFINITY})
  void outOfRangeSpeedMultipliersAreRejected(double invalidSpeed) {
    assertThatThrownBy(() -> SimulationClock.manual(FIXED_START, invalidSpeed))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void seededRandomFactoryIsDeterministicPerSeed() {
    RandomGenerator a = SeededRandomFactory.create(SEED_A);
    RandomGenerator b = SeededRandomFactory.create(SEED_A);
    RandomGenerator c = SeededRandomFactory.create(SEED_B);

    List<Double> seqA = new ArrayList<>();
    List<Double> seqB = new ArrayList<>();
    List<Double> seqC = new ArrayList<>();
    for (int i = 0; i < 50; i++) {
      seqA.add(a.nextGaussian());
      seqB.add(b.nextGaussian());
      seqC.add(c.nextGaussian());
    }

    assertThat(seqB).isEqualTo(seqA);
    assertThat(seqC).isNotEqualTo(seqA);
  }

  private static byte[] recordSimulationBytes(
      long seed, Instant startTime, double speedMultiplier, Duration realStepPerPoll, int polls)
      throws Exception {
    List<ScenarioDefinition> scenarios = DanishScenarioCatalog.loadAll();
    SimulationClock simClock = SimulationClock.manual(startTime, speedMultiplier);
    SensorModelProperties sensorProps = SensorModelProperties.defaults();
    SensorModel sensorModel = new SensorModel(sensorProps, SeededRandomFactory.create(seed));
    OpenSkyStateVectorMapper mapper =
        new OpenSkyStateVectorMapper(
            SurveillanceSource.simulated(SimulatorTrafficConfiguration.SIMULATED_SOURCE_ID),
            new RejectionCounter(),
            new SimpleMeterRegistry());
    SimulatedOpenSkyStateClient client =
        new SimulatedOpenSkyStateClient(
            scenarios, sensorModel, mapper, simClock.asClock(), NORTH_SEA_AND_DENMARK);

    List<OpenSkyPollResult> results = new ArrayList<>(polls);
    for (int i = 0; i < polls; i++) {
      simClock.advanceReal(realStepPerPoll);
      results.add(client.fetchStates());
    }
    return CANONICAL_JSON.writeValueAsBytes(results);
  }

  private static String sha256Hex(byte[] data) throws Exception {
    MessageDigest digest = MessageDigest.getInstance("SHA-256");
    return HexFormat.of().formatHex(digest.digest(data));
  }
}
