package dk.helitrack.domain.airspace;

import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.domain.release.ReleaseLabel;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Verifies Sub-Task 2.5.4 ("Hysteresis and a minimum dwell time, so a track along a boundary does
 * not flood the operator. Done when: The boundary-hugging scenario gives one entry and one exit")
 * and {@code HT-AIR-01} ("raise an entry alert within 2 s of the first report inside an active
 * volume").
 */
class AirspaceAlertStateMachineTest {

  private static final AirspaceVolume KASTRUP_CTR =
      new AirspaceVolume(
          "EKCH-CTR-SYN",
          "Synthetic Kastrup Control Zone",
          AirspaceType.CTR,
          AirspaceClass.D,
          new PolygonRing(
              List.of(
                  new PolygonRing.Vertex(55.52, 12.42),
                  new PolygonRing.Vertex(55.52, 12.82),
                  new PolygonRing.Vertex(55.72, 12.82),
                  new PolygonRing.Vertex(55.72, 12.42),
                  new PolygonRing.Vertex(55.52, 12.42))),
          VerticalLimit.sfc(),
          VerticalLimit.amslFeet(1500.0),
          ActivitySchedule.h24(),
          new ValidityWindow("2026-13", LocalDate.of(2026, 12, 24), null),
          true, ReleaseLabel.OPEN);

  @Test
  @DisplayName("Boundary-hugging scenario emits exactly one ENTERED and one EXITED event")
  void boundaryHuggingScenarioProducesExactlyOneEntryAndOneExit() {
    AirspaceAlertStateMachine machine =
        new AirspaceAlertStateMachine(250.0, Duration.ofSeconds(10), Clock.systemUTC());
    List<AirspaceAlertEvent> events = new ArrayList<>();
    Instant t = Instant.parse("2026-12-30T10:00:00Z");

    // 1. Crosses into CTR at t+0s -> immediate ENTERED.
    machine.evaluate("458801", detection(AirspaceProximity.INSIDE, 0.0, true), t).ifPresent(events::add);

    // 2. Hugs the boundary for 40 seconds, oscillating inside (0 m) and just outside (80–180 m,
    //    inside the 250 m hysteresis band), plus a brief 4 s excursion at 320 m (< 10 s dwell).
    for (int sec = 1; sec <= 40; sec++) {
      Instant reportTime = t.plusSeconds(sec);
      AirspaceDetectionResult sample;
      if (sec >= 20 && sec <= 24) {
        // Brief excursion beyond 250 m lasting only 4 s (< 10 s min exit dwell) -> must NOT exit.
        sample = detection(AirspaceProximity.APPROACHING, 320.0, true);
      } else if (sec % 2 == 0) {
        // Jitters 120 m outside (within 250 m hysteresis band) -> must NOT exit.
        sample = detection(AirspaceProximity.APPROACHING, 120.0, true);
      } else {
        sample = detection(AirspaceProximity.INSIDE, 0.0, true);
      }
      machine.evaluate("458801", sample, reportTime).ifPresent(events::add);
    }

    // Still inside after all boundary oscillations — zero duplicate entries or premature exits.
    assertThat(events).extracting(AirspaceAlertEvent::transition)
        .containsExactly(AirspaceAlertTransition.ENTERED);

    // 3. Genuinely departs: 2,500 m outside (>= 250 m hysteresis) for 14 s (>= 10 s min dwell).
    for (int sec = 41; sec <= 55; sec++) {
      Instant reportTime = t.plusSeconds(sec);
      machine
          .evaluate("458801", detection(AirspaceProximity.OUTSIDE, 2_500.0, true), reportTime)
          .ifPresent(events::add);
    }

    assertThat(events)
        .extracting(AirspaceAlertEvent::transition)
        .containsExactly(AirspaceAlertTransition.ENTERED, AirspaceAlertTransition.EXITED);
    assertThat(machine.currentState("458801", "EKCH-CTR-SYN"))
        .isEqualTo(AirspaceAlertStateMachine.TrackVolumeState.OUTSIDE);
  }

  @Test
  @Tag("HT-AIR-01")
  @DisplayName("HT-AIR-01: raises ENTERED alert within 2 s of first report inside an active volume")
  void raisesEntryAlertWithinTwoSecondsOfFirstReportInsideActiveVolume() {
    AirspaceAlertStateMachine machine =
        new AirspaceAlertStateMachine(250.0, Duration.ofSeconds(10), Clock.systemUTC());
    Instant firstReportInside = Instant.now();

    Optional<AirspaceAlertEvent> event =
        machine.evaluate(
            "458802", detection(AirspaceProximity.INSIDE, 0.0, true), firstReportInside);

    assertThat(event).isPresent();
    assertThat(event.get().transition()).isEqualTo(AirspaceAlertTransition.ENTERED);
    assertThat(event.get().detectionLatencyMillis()).isLessThanOrEqualTo(2_000L);
  }

  @Test
  void inactiveVolumeRaisesNoEntryAlertsAndClearsCleanlyOnDeactivation() {
    AirspaceAlertStateMachine machine =
        new AirspaceAlertStateMachine(250.0, Duration.ofSeconds(10), Clock.systemUTC());
    Instant t = Instant.parse("2026-12-30T20:00:00Z");

    // Inactive volume -> no alert when inside.
    assertThat(machine.evaluate("458803", detection(AirspaceProximity.INSIDE, 0.0, false), t))
        .isEmpty();

    // Active -> enters; then volume deactivates -> clean EXITED.
    assertThat(
            machine.evaluate("458803", detection(AirspaceProximity.INSIDE, 0.0, true), t.plusSeconds(1)))
        .isPresent()
        .get()
        .extracting(AirspaceAlertEvent::transition)
        .isEqualTo(AirspaceAlertTransition.ENTERED);
    assertThat(
            machine.evaluate(
                "458803", detection(AirspaceProximity.INSIDE, 0.0, false), t.plusSeconds(2)))
        .isPresent()
        .get()
        .extracting(AirspaceAlertEvent::transition)
        .isEqualTo(AirspaceAlertTransition.EXITED);
  }

  private static AirspaceDetectionResult detection(
      AirspaceProximity proximity, double distanceMetres, boolean active) {
    boolean inside = proximity == AirspaceProximity.INSIDE;
    boolean approaching = proximity == AirspaceProximity.APPROACHING;
    return new AirspaceDetectionResult(
        KASTRUP_CTR,
        proximity,
        inside,
        approaching,
        distanceMetres,
        VerticalRelation.INSIDE,
        active);
  }
}
