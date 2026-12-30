package dk.helitrack.application.alert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dk.helitrack.domain.alert.AlertCategory;
import dk.helitrack.domain.alert.AlertSeverity;
import dk.helitrack.domain.alert.AlertState;
import dk.helitrack.domain.alert.OperationalAlert;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Verification tests for Sub-Task 2.7.5 (Alert life cycle: raised, acknowledged, cleared, or
 * suppressed; causing values mandatory; unacknowledged critical alerts escalate; {@code HT-PRD-03}
 * records raised/acknowledged/cleared timestamps).
 */
class AlertLifecycleServiceTest {

  private static final Instant T0 = Instant.parse("2026-12-30T11:00:00Z");

  @Test
  @Tag("HT-PRD-03")
  @DisplayName(
      "HT-PRD-03 / 2.7.5: records raised, acknowledged, and cleared timestamps, exposes causing values, and escalates unacknowledged critical alerts")
  void recordsLifecycleTimestampsExposesCausingValuesAndEscalatesCriticalAlerts() {
    AlertLifecycleService service = new AlertLifecycleService(Duration.ofSeconds(30));

    Map<String, String> causingValues =
        Map.of(
            "aircraftA", "458001",
            "aircraftB", "458002",
            "geometry", "HEAD_ON",
            "horizontalCpaMetres", "120",
            "verticalAtCpaMetres", "30",
            "timeToLossSeconds", "42.0");

    // 1. Raise CRITICAL conflict alert -> RAISED with raisedAt and non-empty causingValues.
    OperationalAlert raised =
        service.raise(
            "CONFLICT:458001:458002",
            AlertCategory.CONFLICT,
            AlertSeverity.CRITICAL,
            "HEAD_ON conflict predicted in 42.0 s (CPA 120 m horiz, 30 m vert)",
            causingValues,
            T0);

    assertThat(raised.state()).isEqualTo(AlertState.RAISED);
    assertThat(raised.raisedAt()).isEqualTo(T0);
    assertThat(raised.acknowledgedAt()).isNull();
    assertThat(raised.clearedAt()).isNull();
    assertThat(raised.soundCue()).isEqualTo("ALARM_CONTINUOUS");
    assertThat(raised.causingValues()).containsEntry("horizontalCpaMetres", "120");
    assertThat(raised.causingValues()).containsEntry("timeToLossSeconds", "42.0");
    assertThat(raised.escalated()).isFalse();

    // 2. At t + 20 s (< 30 s): not escalated yet.
    assertThat(service.checkEscalations(T0.plusSeconds(20))).isEmpty();

    // 3. At t + 30 s (unacknowledged CRITICAL): escalates automatically!
    Instant tEscalate = T0.plusSeconds(30);
    List<OperationalAlert> escalatedList = service.checkEscalations(tEscalate);
    assertThat(escalatedList).hasSize(1);
    OperationalAlert escalated = escalatedList.getFirst();
    assertThat(escalated.id()).isEqualTo(raised.id());
    assertThat(escalated.escalated()).isTrue();
    assertThat(escalated.escalationLevel()).isEqualTo(1);
    assertThat(escalated.escalatedAt()).isEqualTo(tEscalate);
    assertThat(escalated.soundCue()).isEqualTo(OperationalAlert.ESCALATED_SOUND_CUE);

    // 4. Operator acknowledges at t + 35 s -> ACKNOWLEDGED with acknowledgedAt recorded.
    Instant tAck = T0.plusSeconds(35);
    OperationalAlert acked = service.acknowledge(raised.id(), "kastrup-monitor-1", tAck).orElseThrow();
    assertThat(acked.state()).isEqualTo(AlertState.ACKNOWLEDGED);
    assertThat(acked.acknowledgedAt()).isEqualTo(tAck);
    assertThat(acked.acknowledgedBy()).isEqualTo("kastrup-monitor-1");
    assertThat(acked.raisedAt()).isEqualTo(T0);

    // 5. Conflict resolves at t + 90 s -> CLEARED with all three HT-PRD-03 timestamps preserved.
    Instant tClear = T0.plusSeconds(90);
    OperationalAlert cleared = service.clear(raised.id(), tClear).orElseThrow();
    assertThat(cleared.state()).isEqualTo(AlertState.CLEARED);
    assertThat(cleared.raisedAt()).isEqualTo(T0);
    assertThat(cleared.acknowledgedAt()).isEqualTo(tAck);
    assertThat(cleared.clearedAt()).isEqualTo(tClear);
    assertThat(service.listOpen()).isEmpty();
  }

  @Test
  @DisplayName(
      "2.7.5: supports suppression, prevents escalation of acknowledged/non-critical alerts, and refuses empty causingValues")
  void supportsSuppressionAndRefusesMissingCausingValues() {
    AlertLifecycleService service = new AlertLifecycleService(Duration.ofSeconds(30));

    // Empty causingValues must be refused.
    assertThatThrownBy(
            () ->
                service.raise(
                    "EMPTY",
                    AlertCategory.AIRSPACE,
                    AlertSeverity.CAUTION,
                    "Missing values",
                    Map.of(),
                    T0))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("causing value");

    // CAUTION alert does not escalate even if left unacknowledged past 30 s.
    OperationalAlert caution =
        service.raise(
            "AIRSPACE:458101:EKCH-CTR-SYN",
            AlertCategory.AIRSPACE,
            AlertSeverity.CAUTION,
            "Approaching EKCH-CTR-SYN (800 m)",
            Map.of("designator", "EKCH-CTR-SYN", "distanceMetres", "800"),
            T0);
    assertThat(caution.soundCue()).isEqualTo("TONE_DOUBLE");
    assertThat(service.checkEscalations(T0.plusSeconds(60))).isEmpty();

    // Suppressing an alert transitions it to SUPPRESSED and records timestamp + reason.
    Instant tSuppress = T0.plusSeconds(10);
    OperationalAlert suppressed =
        service.suppress(caution.id(), "Approved VFR clearance on file", tSuppress).orElseThrow();
    assertThat(suppressed.state()).isEqualTo(AlertState.SUPPRESSED);
    assertThat(suppressed.suppressedAt()).isEqualTo(tSuppress);
    assertThat(suppressed.suppressionReason()).isEqualTo("Approved VFR clearance on file");
    assertThat(suppressed.isOpen()).isFalse();
  }
}
