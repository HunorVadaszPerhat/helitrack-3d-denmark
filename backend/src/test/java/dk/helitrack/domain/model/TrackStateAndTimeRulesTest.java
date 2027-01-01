package dk.helitrack.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.quicktheories.QuickTheory.qt;
import static org.quicktheories.generators.SourceDSL.integers;
import static org.quicktheories.generators.SourceDSL.lists;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Property-based and requirements-based unit tests for Sub-Task 1.2.3 (position reports, track
 * ordering, and staleness rules).
 *
 * <p>Traces to HT-DOM-01 (out-of-range rejection and cause counting) and HT-DOM-03 (late or
 * duplicate reports never replace a newer position for the same aircraft and source).
 */
class TrackStateAndTimeRulesTest {

  private static final Instant BASE_TIME = Instant.parse("2026-12-29T10:00:00Z");
  private static final Icao24 HELI_ADDRESS = Icao24.of("4581A2");
  private static final SurveillanceSource SIM_SOURCE =
      SurveillanceSource.simulated("simulator-esbjerg");

  private static PositionReport reportAt(
      Icao24 icao24,
      SurveillanceSource source,
      Instant applicability,
      Instant receipt,
      double latOffsetDeg,
      Callsign callsign,
      Squawk squawk) {
    return new PositionReport(
        icao24,
        applicability,
        receipt,
        source,
        Wgs84Position.of(55.47 + latOffsetDeg, 8.45),
        PressureAltitude.of(1_500.0, AltitudeUnit.FEET),
        GeometricAltitude.aboveEllipsoid(457.2, AltitudeUnit.METRES),
        callsign,
        squawk,
        GroundSpeed.of(120.0, SpeedUnit.KNOTS),
        TrueTrack.ofDegrees(270.0),
        null,
        ReportQuality.of(8, 9, 3, false));
  }

  @Nested
  @Tag("HT-DOM-03")
  @DisplayName("Property-based ordering and staleness invariants")
  class PropertyBasedTests {

    @Test
    void lateOrDuplicateReportsNeverMoveTrackBackInTimeAcrossArbitrarySequences() {
      // Deterministic seed ensures any discovered counterexample is 100% reproducible in CI.
      qt().withFixedSeed(4581_123L)
          .withExamples(1_000)
          .forAll(lists().of(integers().between(0, 120)).ofSizeBetween(1, 40))
          .checkAssert(
              (List<Integer> secondOffsets) -> {
                PositionReport first =
                    reportAt(
                        HELI_ADDRESS,
                        SIM_SOURCE,
                        BASE_TIME.plusSeconds(secondOffsets.getFirst()),
                        BASE_TIME.plusSeconds(secondOffsets.getFirst() + 1L),
                        0.0001,
                        Callsign.of("OYHTK1"),
                        Squawk.of("7000"));

                TrackState track = TrackState.initialize(first);
                Instant maxSeen = first.timeOfApplicability();

                for (int i = 1; i < secondOffsets.size(); i++) {
                  Instant applicability = BASE_TIME.plusSeconds(secondOffsets.get(i));
                  // Give each incoming report a strictly newer receipt time (never earlier than its
                  // own applicability) and a unique latitude so any accidental overwrite is caught.
                  Instant receiptBase =
                      applicability.isAfter(maxSeen) ? applicability : maxSeen;
                  Instant receipt = receiptBase.plusSeconds(i + 2L);
                  PositionReport incoming =
                      reportAt(
                          HELI_ADDRESS,
                          SIM_SOURCE,
                          applicability,
                          receipt,
                          (i + 1) * 0.0001,
                          null,
                          null);

                  TrackState before = track;
                  TrackUpdateResult result = track.apply(incoming);
                  track = result.state();

                  // Monotonicity invariant: track time never moves backwards.
                  assertThat(track.lastPositionTime())
                      .isAfterOrEqualTo(before.lastPositionTime());

                  if (applicability.isBefore(before.lastPositionTime())) {
                    assertThat(result.outcome()).isEqualTo(UpdateOutcome.REJECTED_LATE);
                    assertThat(track.latestReport()).isEqualTo(before.latestReport());
                  } else if (applicability.equals(before.lastPositionTime())) {
                    assertThat(result.outcome()).isEqualTo(UpdateOutcome.REJECTED_DUPLICATE);
                    assertThat(track.latestReport()).isEqualTo(before.latestReport());
                  } else {
                    assertThat(result.outcome()).isEqualTo(UpdateOutcome.ACCEPTED);
                    assertThat(track.latestReport()).isEqualTo(incoming);
                    maxSeen = applicability;
                  }
                }

                // Final track timestamp must equal the maximum applicability time in the sequence.
                assertThat(track.lastPositionTime()).isEqualTo(maxSeen);
                assertThat(
                        track.acceptedCount()
                            + track.rejectedLateCount()
                            + track.rejectedDuplicateCount())
                    .isEqualTo(secondOffsets.size());
              });
    }

    @Test
    void lateOrDuplicateReplayWithNewerReceiptNeverReplacesLatestPosition() {
      qt().withFixedSeed(4581_124L)
          .withExamples(500)
          .forAll(integers().between(10, 600), integers().between(0, 600))
          .checkAssert(
              (Integer latestSec, Integer deltaBackSec) -> {
                Instant tLatest = BASE_TIME.plusSeconds(latestSec);
                Instant tIncoming = tLatest.minusSeconds(deltaBackSec);
                // Even if the late/duplicate report arrives 30 s after the latest report:
                Instant receiptIncoming = tLatest.plusSeconds(30);

                PositionReport current =
                    reportAt(
                        HELI_ADDRESS,
                        SIM_SOURCE,
                        tLatest,
                        tLatest.plusSeconds(1),
                        0.10,
                        Callsign.of("OYHTK1"),
                        Squawk.of("7000"));
                PositionReport replay =
                    reportAt(
                        HELI_ADDRESS,
                        SIM_SOURCE,
                        tIncoming,
                        receiptIncoming,
                        0.99,
                        Callsign.of("OTHER1"),
                        Squawk.of("7700"));

                TrackState initial = TrackState.initialize(current);
                TrackUpdateResult result = initial.apply(replay);

                assertThat(result.wasAccepted()).isFalse();
                assertThat(result.outcome())
                    .isEqualTo(
                        deltaBackSec == 0
                            ? UpdateOutcome.REJECTED_DUPLICATE
                            : UpdateOutcome.REJECTED_LATE);
                assertThat(result.state().latestReport()).isEqualTo(current);
                assertThat(result.state().lastKnownCallsign()).isEqualTo(Callsign.of("OYHTK1"));
                assertThat(result.state().lastKnownSquawk()).isEqualTo(Squawk.of("7000"));
              });
    }

    @Test
    void freshnessClassificationStrictlyObeysConfiguredStalenessThreshold() {
      qt().withFixedSeed(4581_125L)
          .withExamples(500)
          .forAll(integers().between(1, 300), integers().between(0, 600))
          .checkAssert(
              (Integer thresholdSec, Integer ageSec) -> {
                PositionReport report =
                    reportAt(
                        HELI_ADDRESS,
                        SIM_SOURCE,
                        BASE_TIME,
                        BASE_TIME.plusSeconds(1),
                        0.0,
                        Callsign.of("OYHTK1"),
                        null);
                TrackState track = TrackState.initialize(report);
                Instant now = BASE_TIME.plusSeconds(ageSec);
                Duration threshold = Duration.ofSeconds(thresholdSec);

                TrackFreshness expected =
                    ageSec > thresholdSec ? TrackFreshness.STALE : TrackFreshness.FRESH;
                assertThat(track.freshnessAt(now, threshold)).isEqualTo(expected);
                assertThat(track.dataAgeAt(now)).isEqualTo(Duration.ofSeconds(ageSec));
              });
    }
  }

  @Nested
  @Tag("HT-DOM-01")
  @DisplayName("Position, timestamp, quality, and rejection counter validation")
  class ValidationAndCounterTests {

    @ParameterizedTest
    @CsvSource({
      "-90.0001, 12.0",
      "90.0001, 12.0",
      "55.5, -180.0001",
      "55.5, 180.0001"
    })
    void rejectsOutOfRangeWgs84Positions(double lat, double lon) {
      assertThatThrownBy(() -> Wgs84Position.of(lat, lon))
          .isInstanceOf(DomainValidationException.class)
          .extracting(ex -> ((DomainValidationException) ex).rejectionCause())
          .isEqualTo(RejectionCause.INVALID_POSITION);
    }

    @Test
    void rejectsNonFiniteWgs84Coordinates() {
      assertThatThrownBy(() -> Wgs84Position.of(Double.NaN, 12.0))
          .isInstanceOf(DomainValidationException.class)
          .extracting(ex -> ((DomainValidationException) ex).rejectionCause())
          .isEqualTo(RejectionCause.INVALID_POSITION);

      assertThatThrownBy(() -> Wgs84Position.of(55.5, Double.POSITIVE_INFINITY))
          .isInstanceOf(DomainValidationException.class)
          .extracting(ex -> ((DomainValidationException) ex).rejectionCause())
          .isEqualTo(RejectionCause.INVALID_POSITION);
    }

    @Test
    void rejectsFutureClockSkewBeyondToleranceAndToleratesSmallNtpDrift() {
      // 3 seconds forward skew is within the 5-second NTP tolerance; latency clamps to zero.
      PositionReport minorSkew =
          reportAt(
              HELI_ADDRESS,
              SIM_SOURCE,
              BASE_TIME.plusSeconds(3),
              BASE_TIME,
              0.0,
              null,
              null);
      assertThat(minorSkew.ingestLatency()).isEqualTo(Duration.ZERO);

      // 6 seconds forward skew exceeds MAX_FUTURE_CLOCK_SKEW (5 s) and is rejected.
      assertThatThrownBy(
              () ->
                  reportAt(
                      HELI_ADDRESS,
                      SIM_SOURCE,
                      BASE_TIME.plusSeconds(6),
                      BASE_TIME,
                      0.0,
                      null,
                      null))
          .isInstanceOf(DomainValidationException.class)
          .extracting(ex -> ((DomainValidationException) ex).rejectionCause())
          .isEqualTo(RejectionCause.INVALID_TIMESTAMP);
    }

    @Test
    void acceptsPartialOnGroundReportWithNullOptionalFields() {
      PositionReport partial =
          new PositionReport(
              HELI_ADDRESS,
              BASE_TIME,
              BASE_TIME.plusMillis(450),
              SurveillanceSource.live("opensky"),
              Wgs84Position.of(55.5856, 12.1314),
              null,
              null,
              null,
              null,
              null,
              null,
              null,
              ReportQuality.unknown(true));

      assertThat(partial.ingestLatency()).isEqualTo(Duration.ofMillis(450));
      assertThat(partial.quality().onGround()).isTrue();
      assertThat(partial.quality().hasIntegrityMetrics()).isFalse();
      assertThat(partial.optionalPressureAltitude()).isEmpty();
      assertThat(partial.optionalCallsign()).isEmpty();
    }

    @Test
    void rejectsOutOfRangeQualityMetrics() {
      assertThatThrownBy(() -> ReportQuality.of(12, 9, 3, false))
          .isInstanceOf(DomainValidationException.class)
          .extracting(ex -> ((DomainValidationException) ex).rejectionCause())
          .isEqualTo(RejectionCause.INVALID_QUALITY);

      assertThatThrownBy(() -> ReportQuality.of(8, -1, 3, false))
          .isInstanceOf(DomainValidationException.class)
          .extracting(ex -> ((DomainValidationException) ex).rejectionCause())
          .isEqualTo(RejectionCause.INVALID_QUALITY);

      assertThatThrownBy(() -> ReportQuality.of(8, 9, 4, false))
          .isInstanceOf(DomainValidationException.class)
          .extracting(ex -> ((DomainValidationException) ex).rejectionCause())
          .isEqualTo(RejectionCause.INVALID_QUALITY);
    }

    @Test
    void countsRejectionsByTypedCause() {
      RejectionCounter counter = new RejectionCounter();

      try {
        Icao24.of("ZZZZZZ");
      } catch (DomainValidationException ex) {
        counter.record(ex.rejectionCause());
      }
      try {
        Squawk.of("7800");
      } catch (DomainValidationException ex) {
        counter.record(ex.rejectionCause());
      }
      try {
        Wgs84Position.of(95.0, 12.0);
      } catch (DomainValidationException ex) {
        counter.record(ex.rejectionCause());
      }
      try {
        TrueTrack.ofDegrees(361.0);
      } catch (DomainValidationException ex) {
        counter.record(ex.rejectionCause());
      }
      counter.record(RejectionCause.OUT_OF_ORDER_LATE);

      assertThat(counter.count(RejectionCause.INVALID_ICAO24)).isEqualTo(1L);
      assertThat(counter.count(RejectionCause.INVALID_SQUAWK)).isEqualTo(1L);
      assertThat(counter.count(RejectionCause.INVALID_POSITION)).isEqualTo(1L);
      assertThat(counter.count(RejectionCause.INVALID_TRUE_TRACK)).isEqualTo(1L);
      assertThat(counter.count(RejectionCause.OUT_OF_ORDER_LATE)).isEqualTo(1L);
      assertThat(counter.count(RejectionCause.INVALID_CALLSIGN)).isZero();
      assertThat(counter.total()).isEqualTo(5L);
      assertThat(counter.snapshot()).containsEntry(RejectionCause.INVALID_SQUAWK, 1L);
    }
  }

  @Nested
  @Tag("HT-DOM-03")
  @DisplayName("Track key isolation and metadata carry-forward")
  class TrackBehaviorTests {

    @Test
    void rejectsReportFromDifferentAircraftOrDifferentSource() {
      PositionReport initial =
          reportAt(
              HELI_ADDRESS,
              SIM_SOURCE,
              BASE_TIME,
              BASE_TIME.plusSeconds(1),
              0.0,
              Callsign.of("OYHTK1"),
              Squawk.of("7000"));
      TrackState track = TrackState.initialize(initial);

      PositionReport differentAircraft =
          reportAt(
              Icao24.of("459C10"),
              SIM_SOURCE,
              BASE_TIME.plusSeconds(10),
              BASE_TIME.plusSeconds(11),
              0.5,
              Callsign.of("OYHTK2"),
              Squawk.of("7000"));
      PositionReport differentSource =
          reportAt(
              HELI_ADDRESS,
              SurveillanceSource.live("opensky"),
              BASE_TIME.plusSeconds(10),
              BASE_TIME.plusSeconds(11),
              0.5,
              Callsign.of("OYHTK1"),
              Squawk.of("7000"));

      TrackUpdateResult r1 = track.apply(differentAircraft);
      TrackUpdateResult r2 = track.apply(differentSource);

      assertThat(r1.outcome()).isEqualTo(UpdateOutcome.REJECTED_MISMATCHED_KEY);
      assertThat(r1.state()).isEqualTo(track);
      assertThat(r2.outcome()).isEqualTo(UpdateOutcome.REJECTED_MISMATCHED_KEY);
      assertThat(r2.state()).isEqualTo(track);
    }

    @Test
    void carriesForwardLastKnownCallsignAndSquawkWhenNewerFrameOmitsThem() {
      PositionReport first =
          reportAt(
              HELI_ADDRESS,
              SIM_SOURCE,
              BASE_TIME,
              BASE_TIME.plusSeconds(1),
              0.0,
              Callsign.of("OYHTK1"),
              Squawk.of("7000"));
      PositionReport secondPartial =
          reportAt(
              HELI_ADDRESS,
              SIM_SOURCE,
              BASE_TIME.plusSeconds(5),
              BASE_TIME.plusSeconds(6),
              0.01,
              null,
              null);

      TrackUpdateResult updated = TrackState.initialize(first).apply(secondPartial);

      assertThat(updated.wasAccepted()).isTrue();
      assertThat(updated.state().latestReport()).isEqualTo(secondPartial);
      assertThat(updated.state().optionalLastKnownCallsign()).contains(Callsign.of("OYHTK1"));
      assertThat(updated.state().optionalLastKnownSquawk()).contains(Squawk.of("7000"));
      assertThat(updated.state().freshnessAt(BASE_TIME.plusSeconds(65)))
          .isEqualTo(TrackFreshness.FRESH);
      assertThat(updated.state().freshnessAt(BASE_TIME.plusSeconds(66)))
          .isEqualTo(TrackFreshness.STALE);
    }
  }
}
