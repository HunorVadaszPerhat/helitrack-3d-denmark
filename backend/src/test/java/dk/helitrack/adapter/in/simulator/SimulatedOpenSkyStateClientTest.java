package dk.helitrack.adapter.in.simulator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import dk.helitrack.adapter.in.opensky.GeoBoundingBox;
import dk.helitrack.adapter.in.opensky.OpenSkyPollResult;
import dk.helitrack.adapter.in.opensky.OpenSkyStateObservation;
import dk.helitrack.adapter.in.opensky.OpenSkyStateVectorMapper;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.RejectionCounter;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.model.Wgs84Position;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/**
 * Verifies the simulated OpenSky client (Sub-Task 1.4.3): SIMULATED provenance on every report,
 * configured reporting delay, bounding-box filtering as the live API does it, and the S1 coverage
 * story where coastal receivers lose the Tyra East shuttle and a platform receiver picks it up.
 */
class SimulatedOpenSkyStateClientTest {

  private static final org.slf4j.Logger log =
      org.slf4j.LoggerFactory.getLogger(SimulatedOpenSkyStateClientTest.class);

  private static final Instant START = Instant.parse("2026-12-29T08:00:00Z");
  private static final ReceiverSite ESBJERG = new ReceiverSite("esbjerg", 55.5259, 8.5534, 100.0);
  private static final GeoBoundingBox NORTH_SEA = new GeoBoundingBox(53.0, 58.0, 4.0, 14.0);
  private static final double TYRA_EAST_LAT = 55.719;
  private static final double TYRA_EAST_LON = 4.797;

  private final SimpleMeterRegistry registry = new SimpleMeterRegistry();

  private SimulatedOpenSkyStateClient clientFor(
      MutableTestClock clock, SensorModelProperties sensor, String... scenarioIds)
      throws Exception {
    List<ScenarioDefinition> scenarios = new ArrayList<>();
    for (String id : scenarioIds) {
      scenarios.add(DanishScenarioCatalog.loadById(id));
    }
    OpenSkyStateVectorMapper mapper =
        new OpenSkyStateVectorMapper(
            SurveillanceSource.simulated("helitrack-simulator"), new RejectionCounter(), registry);
    return new SimulatedOpenSkyStateClient(
        scenarios,
        new SensorModel(sensor, new java.util.Random(sensor.seed())),
        mapper,
        clock,
        GeoBoundingBox.DENMARK);
  }

  @Test
  void firstPollBeforeAnySimulationStepReturnsAnEmptyButValidResult() throws Exception {
    MutableTestClock clock = new MutableTestClock(START);
    SimulatedOpenSkyStateClient client =
        clientFor(clock, SensorModelProperties.ideal(), DanishScenarioCatalog.SCENARIO_ROSKILDE_CIRCUITS);

    OpenSkyPollResult result = client.fetchStates();

    assertThat(result.observations()).isEmpty();
    assertThat(result.rejectedCount()).isZero();
    assertThat(result.receivedAt()).isEqualTo(START);
    assertThat(result.rateLimitRemaining()).isEmpty();
  }

  @Test
  void everyReportIsMarkedSimulatedWithInventedCallsignAndRotorcraftCategory() throws Exception {
    MutableTestClock clock = new MutableTestClock(START);
    SimulatedOpenSkyStateClient client =
        clientFor(
            clock,
            SensorModelProperties.defaults().withDropout(0.0, Duration.ZERO),
            DanishScenarioCatalog.SCENARIO_ROSKILDE_CIRCUITS);
    clock.advance(Duration.ofSeconds(120));

    OpenSkyPollResult result = client.fetchStates();

    assertThat(result.observations()).isNotEmpty();
    for (OpenSkyStateObservation observation : result.observations()) {
      PositionReport report = observation.report();
      assertThat(report.source().provenance()).isEqualTo(DataProvenance.SIMULATED);
      assertThat(report.source().sourceId()).isEqualTo("helitrack-simulator");
      assertThat(report.callsign().value()).startsWith("SIM");
      assertThat(report.icao24().isDanishAllocation()).isTrue();
      assertThat(observation.isReportedRotorcraft()).isTrue();
    }
  }

  @Test
  void reportAgeEqualsTheConfiguredDelayToWithinOneSimulationSecond() throws Exception {
    MutableTestClock clock = new MutableTestClock(START);
    SensorModelProperties sensor =
        SensorModelProperties.ideal().withDelay(Duration.ofSeconds(3), Duration.ZERO);
    SimulatedOpenSkyStateClient client =
        clientFor(clock, sensor, DanishScenarioCatalog.SCENARIO_ROSKILDE_CIRCUITS);
    clock.advance(Duration.ofSeconds(120));

    OpenSkyPollResult result = client.fetchStates();

    assertThat(result.observations()).isNotEmpty();
    for (OpenSkyStateObservation observation : result.observations()) {
      Duration age =
          Duration.between(
              observation.report().timeOfApplicability(), observation.report().timeOfReceipt());
      assertThat(age.toMillis()).isBetween(3_000L, 3_999L);
    }
  }

  @Test
  void boundingBoxFiltersTheSameWayTheLiveApiDoes() throws Exception {
    MutableTestClock clock = new MutableTestClock(START);
    SimulatedOpenSkyStateClient client =
        clientFor(
            clock, SensorModelProperties.ideal(), DanishScenarioCatalog.SCENARIO_ROSKILDE_CIRCUITS);
    clock.advance(Duration.ofSeconds(120));

    OpenSkyPollResult everywhere = client.fetchStates(GeoBoundingBox.DENMARK);
    OpenSkyPollResult faraway = client.fetchStates(new GeoBoundingBox(54.5, 55.0, 14.0, 15.0));

    assertThat(everywhere.observations()).hasSize(1);
    assertThat(faraway.observations()).isEmpty();
    assertThat(faraway.rejectedCount()).isZero();
  }

  @Test
  void parkedHelicoptersStaySilentUntilTheirDepartureDelayElapses() throws Exception {
    MutableTestClock clock = new MutableTestClock(START);
    SimulatedOpenSkyStateClient client =
        clientFor(
            clock,
            SensorModelProperties.ideal().withReceivers(List.of(ESBJERG)),
            DanishScenarioCatalog.SCENARIO_ESBJERG_TYRA_SHUTTLE);

    clock.advance(Duration.ofSeconds(60));
    List<String> early = callsigns(client.fetchStates());
    clock.advance(Duration.ofSeconds(180));
    List<String> later = callsigns(client.fetchStates());

    assertThat(early).containsExactly("SIMSHU1");
    assertThat(later).containsExactlyInAnyOrder("SIMSHU1", "SIMSHU2");
  }

  @Test
  void coastalReceiversLoseTheShuttleAtTheRadioHorizonAndAPlatformReceiverPicksItUp()
      throws Exception {
    // Scenario S1: Esbjerg to Tyra East, 128 NM. Coast hears SIMSHU1 (1,500 ft) out to ~60 NM;
    // a platform receiver on Tyra East hears it again from about 65 NM from Esbjerg.
    ReceiverSite tyraPlatform = new ReceiverSite("tyra-east", TYRA_EAST_LAT, TYRA_EAST_LON, 150.0);
    Map<String, List<Double>> coastOnly = flownRanges(List.of(ESBJERG));
    Map<String, List<Double>> withPlatform = flownRanges(List.of(ESBJERG, tyraPlatform));

    double coastOnlyMax = coastOnly.get("SIMSHU1").stream().mapToDouble(d -> d).max().orElseThrow();
    List<Double> platformRanges = withPlatform.get("SIMSHU1");
    double platformMax = platformRanges.stream().mapToDouble(d -> d).max().orElseThrow();

    double gapStart =
        platformRanges.stream().mapToDouble(d -> d).filter(d -> d <= 60.5).max().orElseThrow();
    double gapEnd =
        platformRanges.stream().mapToDouble(d -> d).filter(d -> d >= 64.0).min().orElseThrow();
    log.info(
        "S1 coverage: coast-only max range {} NM; with platform receiver max {} NM; "
            + "radio silence from {} NM to {} NM",
        String.format("%.1f", coastOnlyMax),
        String.format("%.1f", platformMax),
        String.format("%.1f", gapStart),
        String.format("%.1f", gapEnd));

    assertThat(coastOnlyMax).isBetween(55.0, 60.5);
    assertThat(platformMax).isGreaterThan(120.0);
    assertThat(platformRanges).noneMatch(range -> range > 60.5 && range < 64.0);
    assertThat(platformRanges).anyMatch(range -> range >= 65.5 && range <= 70.0);
  }

  /** Polls every 5 s for 70 minutes and returns Esbjerg ranges (NM) of what was seen, per callsign. */
  private Map<String, List<Double>> flownRanges(List<ReceiverSite> receivers) throws Exception {
    MutableTestClock clock = new MutableTestClock(START);
    SimulatedOpenSkyStateClient client =
        clientFor(
            clock,
            SensorModelProperties.ideal().withReceivers(receivers),
            DanishScenarioCatalog.SCENARIO_ESBJERG_TYRA_SHUTTLE);
    Map<String, List<Double>> ranges = new TreeMap<>();
    for (int second = 5; second <= 70 * 60; second += 5) {
      clock.advance(Duration.ofSeconds(5));
      for (OpenSkyStateObservation o : client.fetchStates(NORTH_SEA).observations()) {
        Wgs84Position p = o.report().position();
        ranges
            .computeIfAbsent(o.report().callsign().value(), key -> new ArrayList<>())
            .add(Wgs84Geodesy.distanceNauticalMiles(ESBJERG.position(), p));
      }
    }
    return ranges;
  }

  private static List<String> callsigns(OpenSkyPollResult result) {
    return result.observations().stream().map(o -> o.report().callsign().value()).sorted().toList();
  }
}
