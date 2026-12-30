package dk.helitrack.domain.prediction;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Verification tests for Sub-Task 2.7.3 (Track life cycle: TENTATIVE -> CONFIRMED -> COASTING ->
 * DROPPED, growing 95% uncertainty ellipse while coasting, and Scenario S1 coasting re-acquisition).
 */
class TrackLifecycleManagerTest {

  private static final Instant T0 = Instant.parse("2026-12-30T08:00:00Z");
  private static final MeasurementNoise NOISE = MeasurementNoise.fromNacp(9); // 15 m 1-sigma

  @Test
  @DisplayName(
      "2.7.3: lost track transitions TENTATIVE -> CONFIRMED -> COASTING, grows its ellipse, then DROPs with an event")
  void lostTrackCoastsGrowsEllipseAndDropsWithEvent() {
    TrackLifecyclePolicy policy =
        new TrackLifecyclePolicy(
            3, Duration.ofSeconds(15), Duration.ofSeconds(60), Duration.ofSeconds(20));
    TrackLifecycleManager manager = new TrackLifecycleManager(policy);

    double lat = 55.5259;
    double lon = 8.5534;
    double speedMps = 120.0 * KinematicState.KNOTS_TO_MPS;

    // 1. Report #1 -> TENTATIVE.
    Optional<TrackLifecycleEvent> e1 =
        manager.ingest("458101", new PositionMeasurement(lat, lon, 457.2, speedMps, 275.0, NOISE, T0));
    assertThat(e1).isPresent();
    assertThat(e1.get().previousPhase()).isNull();
    assertThat(e1.get().newPhase()).isEqualTo(TrackLifecyclePhase.TENTATIVE);

    // 2. Report #2 -> still TENTATIVE (no transition event).
    Wgs84Ellipsoid.DirectResult p2 = Wgs84Ellipsoid.direct(lat, lon, 275.0, speedMps * 2.0);
    assertThat(
            manager.ingest(
                "458101",
                new PositionMeasurement(
                    p2.latitudeDegrees(), p2.longitudeDegrees(), 457.2, null, null, NOISE, T0.plusSeconds(2))))
        .isEmpty();

    // 3. Report #3 -> CONFIRMED.
    Wgs84Ellipsoid.DirectResult p3 = Wgs84Ellipsoid.direct(lat, lon, 275.0, speedMps * 4.0);
    Instant lastReportAt = T0.plusSeconds(4);
    Optional<TrackLifecycleEvent> e3 =
        manager.ingest(
            "458101",
            new PositionMeasurement(
                p3.latitudeDegrees(), p3.longitudeDegrees(), 457.2, null, null, NOISE, lastReportAt));
    assertThat(e3).isPresent();
    assertThat(e3.get().previousPhase()).isEqualTo(TrackLifecyclePhase.TENTATIVE);
    assertThat(e3.get().newPhase()).isEqualTo(TrackLifecyclePhase.CONFIRMED);

    ManagedTrackSnapshot confirmedSnap = manager.snapshot("458101", lastReportAt).orElseThrow();
    assertThat(confirmedSnap.predicted()).isFalse();
    double confirmedSemiMajor = confirmedSnap.uncertaintyEllipse().semiMajorMetres();

    // 4. Silence for 15 s -> transitions to COASTING.
    Instant tCoastStart = lastReportAt.plusSeconds(15);
    List<TrackLifecycleEvent> coastEvents = manager.advanceTime(tCoastStart);
    assertThat(coastEvents).hasSize(1);
    assertThat(coastEvents.getFirst().previousPhase()).isEqualTo(TrackLifecyclePhase.CONFIRMED);
    assertThat(coastEvents.getFirst().newPhase()).isEqualTo(TrackLifecyclePhase.COASTING);

    ManagedTrackSnapshot coast15 = manager.snapshot("458101", tCoastStart).orElseThrow();
    assertThat(coast15.phase()).isEqualTo(TrackLifecyclePhase.COASTING);
    assertThat(coast15.predicted()).isTrue();
    assertThat(coast15.uncertaintyEllipse().semiMajorMetres()).isGreaterThan(confirmedSemiMajor);

    // 5. Silence for 35 s and 55 s -> still COASTING, uncertainty ellipse grows monotonically.
    Instant tCoast35 = lastReportAt.plusSeconds(35);
    assertThat(manager.advanceTime(tCoast35)).isEmpty();
    ManagedTrackSnapshot coast35 = manager.snapshot("458101", tCoast35).orElseThrow();
    assertThat(coast35.uncertaintyEllipse().semiMajorMetres())
        .isGreaterThan(coast15.uncertaintyEllipse().semiMajorMetres());
    assertThat(coast35.uncertaintyEllipse().areaSquareMetres())
        .isGreaterThan(coast15.uncertaintyEllipse().areaSquareMetres());

    Instant tCoast55 = lastReportAt.plusSeconds(55);
    assertThat(manager.advanceTime(tCoast55)).isEmpty();
    ManagedTrackSnapshot coast55 = manager.snapshot("458101", tCoast55).orElseThrow();
    assertThat(coast55.uncertaintyEllipse().semiMajorMetres())
        .isGreaterThan(coast35.uncertaintyEllipse().semiMajorMetres());

    // 6. Silence reaches configured dropAfter (60 s) -> emits DROPPED event and removes track.
    Instant tDrop = lastReportAt.plusSeconds(60);
    List<TrackLifecycleEvent> dropEvents = manager.advanceTime(tDrop);
    assertThat(dropEvents).hasSize(1);
    TrackLifecycleEvent dropped = dropEvents.getFirst();
    assertThat(dropped.previousPhase()).isEqualTo(TrackLifecyclePhase.COASTING);
    assertThat(dropped.newPhase()).isEqualTo(TrackLifecyclePhase.DROPPED);
    assertThat(dropped.uncertaintyEllipse().semiMajorMetres())
        .isGreaterThan(coast55.uncertaintyEllipse().semiMajorMetres());
    assertThat(manager.activeCount()).isZero();
    assertThat(manager.snapshot("458101", tDrop)).isEmpty();
  }

  @Test
  @DisplayName(
      "2.7.3 / Scenario S1: coasting helicopter re-acquired by platform receiver returns to CONFIRMED")
  void coastingTrackReAcquiredReturnsToConfirmedAndShrinksEllipse() {
    TrackLifecycleManager manager = new TrackLifecycleManager();
    double lat = 55.60;
    double lon = 6.50;
    double speedMps = 60.0;

    // Confirm track with 3 reports.
    for (int i = 0; i < 3; i++) {
      Wgs84Ellipsoid.DirectResult p = Wgs84Ellipsoid.direct(lat, lon, 275.0, speedMps * i * 2.0);
      manager.ingest(
          "458202",
          new PositionMeasurement(
              p.latitudeDegrees(), p.longitudeDegrees(), 457.2, i == 0 ? speedMps : null, i == 0 ? 275.0 : null, NOISE, T0.plusSeconds(i * 2L)));
    }

    // Coast for 25 s (beyond 15 s coast threshold, before 60 s drop threshold).
    Instant tCoast = T0.plusSeconds(4 + 25);
    assertThat(manager.advanceTime(tCoast)).hasSize(1);
    double coastSemiMajor = manager.snapshot("458202", tCoast).orElseThrow().uncertaintyEllipse().semiMajorMetres();

    // Platform receiver picks up the helicopter at t + 30 s.
    Instant tReacquire = T0.plusSeconds(4 + 30);
    Wgs84Ellipsoid.DirectResult pReacq = Wgs84Ellipsoid.direct(lat, lon, 275.0, speedMps * 34.0);
    Optional<TrackLifecycleEvent> reacqEvent =
        manager.ingest(
            "458202",
            new PositionMeasurement(
                pReacq.latitudeDegrees(), pReacq.longitudeDegrees(), 457.2, null, null, NOISE, tReacquire));

    assertThat(reacqEvent).isPresent();
    assertThat(reacqEvent.get().previousPhase()).isEqualTo(TrackLifecyclePhase.COASTING);
    assertThat(reacqEvent.get().newPhase()).isEqualTo(TrackLifecyclePhase.CONFIRMED);
    assertThat(reacqEvent.get().uncertaintyEllipse().semiMajorMetres()).isLessThan(coastSemiMajor);
  }
}
