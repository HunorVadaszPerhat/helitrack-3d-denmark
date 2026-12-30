package dk.helitrack.adapter.in.simulator;

import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.adapter.in.opensky.FeedHealthState;
import dk.helitrack.adapter.in.opensky.GeoBoundingBox;
import dk.helitrack.adapter.in.opensky.AtomicFileCreditBudgetStore;
import dk.helitrack.adapter.in.opensky.OpenSkyCreditBudgetScheduler;
import dk.helitrack.adapter.in.opensky.OpenSkyFeedHealthMonitor;
import dk.helitrack.adapter.in.opensky.OpenSkyPollResult;
import dk.helitrack.adapter.in.opensky.OpenSkySchedulerProperties;
import dk.helitrack.adapter.in.opensky.OpenSkyStateClient;
import dk.helitrack.adapter.in.opensky.OpenSkyStateObservation;
import dk.helitrack.adapter.in.opensky.ScheduledPollOutcome;
import dk.helitrack.domain.classification.AircraftTypeTable;
import dk.helitrack.domain.classification.HelicopterClassifier;
import dk.helitrack.domain.model.AltitudeReference;
import dk.helitrack.domain.model.AltitudeUnit;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.PositionReport;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.InputStream;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * One consumer-side contract that every traffic source must honour (Sub-Task 1.4.3).
 *
 * <p>The live OpenSky client and the simulated client are exercised by the very same assertions,
 * written from the point of view of what downstream code relies on: report shape, altitude units
 * and datums, delay semantics, helicopter classification, the credit-budget scheduler, and feed
 * health. The only things allowed to differ between sources are the identity of the source and
 * its {@link DataProvenance}.
 */
abstract class TrafficSourceContractTest {

  @TempDir Path tempDir;

  /** Builds the client under test. {@code clock} is shared with the scheduler and monitor. */
  abstract OpenSkyStateClient createClient(MutableTestClock clock) throws Exception;

  /** Moves the world forward so the source has something to show. */
  abstract void warmUp(MutableTestClock clock);

  abstract DataProvenance expectedProvenance();

  /** Releases resources such as a loopback server. */
  void shutDown() {}

  /** Timestamp the clock starts on. */
  abstract Instant startTime();

  private MutableTestClock clock;
  private OpenSkyStateClient client;

  private OpenSkyStateClient ready() throws Exception {
    if (client == null) {
      clock = new MutableTestClock(startTime());
      client = createClient(clock);
      warmUp(clock);
    }
    return client;
  }

  @org.junit.jupiter.api.AfterEach
  void tearDownSource() {
    shutDown();
  }

  @Test
  void pollResultHasTheSharedShapeWithNoRejections() throws Exception {
    OpenSkyPollResult result = ready().fetchStates(GeoBoundingBox.DENMARK);

    assertThat(result.observations()).isNotEmpty();
    assertThat(result.rejectedCount()).isZero();
    assertThat(result.snapshotTime()).isBeforeOrEqualTo(result.receivedAt().plusSeconds(1));
    assertThat(result.acceptedCount()).isEqualTo(result.observations().size());
    assertThat(result.emergencySquawkObservations()).isNotNull();
  }

  @Test
  void everyReportCarriesTheExpectedProvenanceAndConsistentTimes() throws Exception {
    OpenSkyPollResult result = ready().fetchStates(GeoBoundingBox.DENMARK);

    for (OpenSkyStateObservation observation : result.observations()) {
      PositionReport report = observation.report();
      assertThat(report.source().provenance()).isEqualTo(expectedProvenance());
      assertThat(report.timeOfApplicability()).isBeforeOrEqualTo(report.timeOfReceipt());
      assertThat(Duration.between(report.timeOfApplicability(), report.timeOfReceipt()))
          .isLessThan(Duration.ofMinutes(1));
      assertThat(report.position().latitudeDegrees()).isBetween(54.5, 57.8);
      assertThat(report.position().longitudeDegrees()).isBetween(7.8, 15.3);
    }
  }

  @Test
  void altitudesKeepExplicitUnitsAndDatumsOnEverySource() throws Exception {
    OpenSkyPollResult result = ready().fetchStates(GeoBoundingBox.DENMARK);

    long withAltitude =
        result.observations().stream()
            .map(OpenSkyStateObservation::report)
            .filter(report -> report.pressureAltitude() != null)
            .peek(
                report -> {
                  assertThat(report.pressureAltitude().unit()).isEqualTo(AltitudeUnit.METRES);
                  assertThat(report.pressureAltitude().reference())
                      .isEqualTo(AltitudeReference.STANDARD_PRESSURE_1013_25_HPA);
                  if (report.geometricAltitude() != null) {
                    assertThat(report.geometricAltitude().unit()).isEqualTo(AltitudeUnit.METRES);
                    assertThat(report.geometricAltitude().reference())
                        .isEqualTo(AltitudeReference.WGS84_ELLIPSOID);
                  }
                })
            .count();
    assertThat(withAltitude).isPositive();
  }

  @Test
  void theSameClassifierRecognisesAtLeastOneHelicopterOnEverySource() throws Exception {
    HelicopterClassifier classifier = classifier();
    OpenSkyPollResult result = ready().fetchStates(GeoBoundingBox.DENMARK);

    long helicopters =
        result.observations().stream()
            .filter(
                o ->
                    classifier
                        .classify(o.report().icao24(), o.emitterCategory())
                        .isHelicopter())
            .count();

    assertThat(helicopters).isPositive();
  }

  @Test
  void theCreditBudgetSchedulerAndFeedMonitorWorkUnchanged() throws Exception {
    OpenSkyStateClient source = ready();
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    OpenSkyFeedHealthMonitor monitor =
        new OpenSkyFeedHealthMonitor("contract-feed", 3, Duration.ofSeconds(90), registry, clock);
    OpenSkySchedulerProperties properties =
        new OpenSkySchedulerProperties(
            false,
            4_000,
            0.90,
            0.30,
            Duration.ofSeconds(30),
            2,
            Duration.ofMinutes(5),
            tempDir.resolve("budget.properties"));
    OpenSkyCreditBudgetScheduler scheduler =
        new OpenSkyCreditBudgetScheduler(
            source,
            GeoBoundingBox.DENMARK,
            properties,
            new AtomicFileCreditBudgetStore(properties.stateFile()),
            monitor,
            registry,
            clock);

    ScheduledPollOutcome first = scheduler.pollIfDue();
    ScheduledPollOutcome immediate = scheduler.pollIfDue();

    assertThat(first.status()).isEqualTo(ScheduledPollOutcome.Status.EXECUTED);
    assertThat(first.pollResult()).isPresent();
    assertThat(first.pollResult().get().observations()).isNotEmpty();
    assertThat(first.budget().spentCreditsToday()).isGreaterThanOrEqualTo(1);
    assertThat(immediate.status()).isEqualTo(ScheduledPollOutcome.Status.SKIPPED_INTERVAL);
    assertThat(monitor.snapshot().state()).isEqualTo(FeedHealthState.HEALTHY);
  }

  private static HelicopterClassifier classifier() throws Exception {
    try (InputStream in =
        TrafficSourceContractTest.class
            .getClassLoader()
            .getResourceAsStream("reference/icao-aircraft-types.csv")) {
      return new HelicopterClassifier(AircraftTypeTable.fromCsv(in));
    }
  }
}
