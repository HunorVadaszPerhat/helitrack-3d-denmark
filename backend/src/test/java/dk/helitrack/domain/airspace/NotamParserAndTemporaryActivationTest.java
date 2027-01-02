package dk.helitrack.domain.airspace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import dk.helitrack.application.airspace.TemporaryActivationRegistry;
import dk.helitrack.domain.release.ReleaseLabel;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for Sub-Task 2.5.6 (Temporary areas — manual windows and ICAO NOTAM Q-line
 * activations; {@code HT-AIR-01}).
 */
class NotamParserAndTemporaryActivationTest {

  private static final AirspaceVolume RESTRICTED_ZONE =
      new AirspaceVolume(
          "EKR-101-SYN",
          "Synthetic Bornholm Restricted Area",
          AirspaceType.RESTRICTED,
          AirspaceClass.UNCLASSIFIED,
          new PolygonRing(
              List.of(
                  new PolygonRing.Vertex(54.98, 14.65),
                  new PolygonRing.Vertex(54.98, 15.15),
                  new PolygonRing.Vertex(55.28, 15.15),
                  new PolygonRing.Vertex(55.28, 14.65),
                  new PolygonRing.Vertex(54.98, 14.65))),
          VerticalLimit.sfc(),
          VerticalLimit.amslFeet(3500.0),
          new ActivitySchedule(
              false,
              LocalTime.of(7, 0),
              LocalTime.of(17, 0),
              Set.of(
                  java.time.DayOfWeek.MONDAY,
                  java.time.DayOfWeek.TUESDAY,
                  java.time.DayOfWeek.WEDNESDAY,
                  java.time.DayOfWeek.THURSDAY,
                  java.time.DayOfWeek.FRIDAY),
              "MON-FRI 0700-1700 UTC"),
          new ValidityWindow("2026-13", LocalDate.of(2026, 12, 24), null),
          true, ReleaseLabel.OPEN);

  @Test
  @DisplayName("Parses an ICAO NOTAM Q-line into FIR, Q-code, FL limits, coordinates, and radius")
  void parsesValidIcaoNotamQLine() {
    NotamQLine q = NotamParser.parseQLine("Q) EKDK/QRTCA/IV/BO/W/000/035/5508N01454E015");

    assertThat(q.fir()).isEqualTo("EKDK");
    assertThat(q.qCode()).isEqualTo("QRTCA");
    assertThat(q.traffic()).isEqualTo("IV");
    assertThat(q.purpose()).isEqualTo("BO");
    assertThat(q.scope()).isEqualTo("W");
    assertThat(q.lowerFl()).isZero();
    assertThat(q.upperFl()).isEqualTo(35);
    assertThat(q.toLowerLimit()).isEqualTo(VerticalLimit.sfc());
    assertThat(q.toUpperLimit()).isEqualTo(new VerticalLimit(35, VerticalDatum.FL));
    assertThat(q.centerLatitude()).isCloseTo(55.0 + 8.0 / 60.0, within(1e-6));
    assertThat(q.centerLongitude()).isCloseTo(14.0 + 54.0 / 60.0, within(1e-6));
    assertThat(q.radiusNm()).isEqualTo(15);
    assertThat(q.isAirspaceActivation()).isTrue();
  }

  @Test
  @DisplayName("Rejects malformed NOTAM Q-lines and invalid coordinate minutes")
  void rejectsInvalidNotamQLines() {
    assertThatThrownBy(() -> NotamParser.parseQLine("NOT A Q LINE"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> NotamParser.parseQLine("Q) EKDK/QRTCA/IV/BO/W/000/035/5565N01454E015"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("latitude minutes");
    assertThatThrownBy(
            () -> NotamParser.parseQLine("Q) EKDK/QRTCA/IV/BO/W/050/010/5508N01454E015"))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @Tag("HT-AIR-01")
  @DisplayName(
      "2.5.6: manually activated restricted area raises alerts ONLY inside its activation window")
  void manualTemporaryActivationRaisesAlertsOnlyInsideWindow() {
    TemporaryActivationRegistry registry = new TemporaryActivationRegistry();
    // Saturday 2026-12-26: standing MON-FRI schedule is inactive all day.
    Instant windowStart = Instant.parse("2026-12-26T09:00:00Z");
    Instant windowEnd = Instant.parse("2026-12-26T11:00:00Z");

    TemporaryActivation activation =
        registry.activateManual("EKR-101-SYN", windowStart, windowEnd, "Weekend SAR exercise");
    assertThat(activation.source()).isEqualTo(ActivationSource.MANUAL);

    AirspaceAlertStateMachine sm =
        new AirspaceAlertStateMachine(
            250.0, Duration.ofSeconds(10), Clock.fixed(windowStart, ZoneOffset.UTC));

    // 1. Before window (08:59:59Z): aircraft inside polygon raises NO alert.
    Instant before = Instant.parse("2026-12-26T08:59:59Z");
    assertThat(sm.evaluate("458001", insideDetection(registry, before), before)).isEmpty();

    // 2. Inside window (09:00:00Z): aircraft inside polygon immediately raises ENTERED alert.
    Optional<AirspaceAlertEvent> entered =
        sm.evaluate("458001", insideDetection(registry, windowStart), windowStart);
    assertThat(entered).isPresent();
    assertThat(entered.get().transition()).isEqualTo(AirspaceAlertTransition.ENTERED);

    // 3. Mid-window (10:30:00Z): steady inside emits no duplicate alert.
    Instant mid = Instant.parse("2026-12-26T10:30:00Z");
    assertThat(sm.evaluate("458001", insideDetection(registry, mid), mid)).isEmpty();

    // 4. At window end (11:00:00Z, half-open): area deactivates -> EXITED event.
    Optional<AirspaceAlertEvent> deactivated =
        sm.evaluate("458001", insideDetection(registry, windowEnd), windowEnd);
    assertThat(deactivated).isPresent();
    assertThat(deactivated.get().transition()).isEqualTo(AirspaceAlertTransition.EXITED);

    // 5. After window (11:05:00Z): a second aircraft entering raises NO alert.
    Instant after = Instant.parse("2026-12-26T11:05:00Z");
    assertThat(sm.evaluate("458002", insideDetection(registry, after), after)).isEmpty();
  }

  @Test
  @Tag("HT-AIR-01")
  @DisplayName(
      "2.5.6: NOTAM Q-line activated restricted area raises alerts ONLY inside its B)/C) window")
  void notamQLineActivationRaisesAlertsOnlyInsideWindow() {
    String notam =
        """
        (A0412/26 NOTAMN
        Q) EKDK/QRTCA/IV/BO/W/000/035/5508N01454E015
        A) EKDK B) 2612271300 C) 2612271500
        E) TEMPORARY RESTRICTED AREA EKR-101-SYN ACTIVE FOR NAVAL GUNNERY
        F) SFC G) 3500FT AMSL)
        """;

    TemporaryActivationRegistry registry = new TemporaryActivationRegistry();
    TemporaryActivation activation = registry.activateFromNotam(notam, null);

    assertThat(activation.id()).isEqualTo("A0412/26");
    assertThat(activation.designator()).isEqualTo("EKR-101-SYN");
    assertThat(activation.source()).isEqualTo(ActivationSource.NOTAM);
    assertThat(activation.activeFrom()).isEqualTo(Instant.parse("2026-12-27T13:00:00Z"));
    assertThat(activation.activeUntil()).isEqualTo(Instant.parse("2026-12-27T15:00:00Z"));

    AirspaceAlertStateMachine sm =
        new AirspaceAlertStateMachine(
            250.0, Duration.ofSeconds(10), Clock.fixed(activation.activeFrom(), ZoneOffset.UTC));

    // Sunday 2026-12-27: outside NOTAM window -> zero alerts.
    Instant before = Instant.parse("2026-12-27T12:55:00Z");
    assertThat(sm.evaluate("458111", insideDetection(registry, before), before)).isEmpty();

    // Inside NOTAM window -> ENTERED alert.
    Instant during = Instant.parse("2026-12-27T13:15:00Z");
    Optional<AirspaceAlertEvent> entered =
        sm.evaluate("458111", insideDetection(registry, during), during);
    assertThat(entered).isPresent();
    assertThat(entered.get().transition()).isEqualTo(AirspaceAlertTransition.ENTERED);

    // After NOTAM C) time -> deactivated and new entries produce zero alerts.
    Instant after = Instant.parse("2026-12-27T15:01:00Z");
    Optional<AirspaceAlertEvent> exited =
        sm.evaluate("458111", insideDetection(registry, after), after);
    assertThat(exited).isPresent();
    assertThat(exited.get().transition()).isEqualTo(AirspaceAlertTransition.EXITED);
    assertThat(sm.evaluate("458222", insideDetection(registry, after), after)).isEmpty();
  }

  private static AirspaceDetectionResult insideDetection(
      TemporaryActivationRegistry registry, Instant at) {
    boolean effectiveActive =
        RESTRICTED_ZONE.activity().isActiveAt(at)
            || registry.isTemporarilyActive(RESTRICTED_ZONE.designator(), at);
    return new AirspaceDetectionResult(
        RESTRICTED_ZONE,
        AirspaceProximity.INSIDE,
        true,
        false,
        0.0,
        VerticalRelation.INSIDE,
        effectiveActive);
  }
}
