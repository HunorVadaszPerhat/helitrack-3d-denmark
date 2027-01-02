package dk.helitrack.application.replay;

import static dk.helitrack.domain.release.ReleaseLabel.OPEN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dk.helitrack.domain.replay.AlertTimingShift;
import dk.helitrack.domain.replay.RecordedEventType;
import dk.helitrack.domain.replay.RecordedSurveillanceEvent;
import dk.helitrack.domain.replay.ReplayAlertComparison;
import dk.helitrack.domain.replay.ReplayAlertRecord;
import dk.helitrack.domain.replay.ReplayMode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Verification tests for Sub-Task 3.1.3 ("As seen, and as recomputed"; Scenario S6).
 *
 * <p>Done when: A changed threshold appears as a clear list of added and removed alerts.
 */
class ReplayComparisonTest {

  private static final Instant T0 = Instant.parse("2026-12-29T09:00:00Z");
  private static final Pattern DIST_NM_PATTERN = Pattern.compile("\"distNm\":([0-9.]+)");
  private static final Pattern ALT_FT_PATTERN = Pattern.compile("\"correctedAltFt\":([0-9.]+)");
  private static final Pattern KEY_PATTERN = Pattern.compile("\"alertKey\":\"([^\"]+)\"");
  private static final Pattern TYPE_PATTERN = Pattern.compile("\"alertType\":\"([^\"]+)\"");
  private static final Pattern SEV_PATTERN = Pattern.compile("\"severity\":\"([^\"]+)\"");

  private final ReplayComparisonService comparisonService = new ReplayComparisonService();

  @Test
  @DisplayName("3.1.3: identical rules produce zero added, removed, or changed alerts")
  void identicalRulesProduceNoDifferences() {
    ReplaySession session = buildScenarioS3Session();

    ReplayAlertComparison diff =
        comparisonService.compare(
            session,
            "rules-2026-12",
            "rules-2026-12",
            this::extractAsSeen,
            thresholdEvaluator(3.0, 0.0, 1400.0, Double.NEGATIVE_INFINITY));

    assertThat(diff.hasDifferences()).isFalse();
    assertThat(diff.asSeenAlerts()).hasSize(3);
    assertThat(diff.recomputedAlerts()).hasSize(3);
    assertThat(diff.addedAlerts()).isEmpty();
    assertThat(diff.removedAlerts()).isEmpty();
    assertThat(diff.changedAlerts()).isEmpty();
    assertThat(diff.unchangedAlerts()).hasSize(3);
  }

  @Test
  @Tag("HT-RPL-01")
  @DisplayName(
      "3.1.3 Done-when (Scenario S6): changed thresholds appear as a clear list of added, removed, and shifted alerts")
  void changedThresholdsAppearAsClearListOfAddedAndRemovedAlerts() {
    ReplaySession session = buildScenarioS3Session();

    // New rules (rules-2027-01):
    // 1. Approach warning widened from 3.0 NM -> 5.0 NM (fires 60 s earlier -> TIMING SHIFT)
    // 2. Corridor altitude cap raised from 1400 ft -> 1600 ft (1450 ft no longer fires -> REMOVED)
    // 3. New low-altitude QNH caution enabled at <= 1200 ft (fires at 1150 ft -> ADDED)
    // 4. EKCH CTR entry threshold stays 0.0 NM -> UNCHANGED
    ReplayAlertComparison diff =
        comparisonService.compare(
            session,
            "rules-2026-12",
            "rules-2027-01",
            this::extractAsSeen,
            thresholdEvaluator(5.0, 0.0, 1600.0, 1200.0));

    assertThat(diff.hasDifferences()).isTrue();
    assertThat(diff.baselineRuleVersion()).isEqualTo("rules-2026-12");
    assertThat(diff.recomputedRuleVersion()).isEqualTo("rules-2027-01");

    // Added: LOW_QNH_TERRAIN_CAUTION (did not exist in baseline)
    assertThat(diff.addedAlerts())
        .extracting(ReplayAlertRecord::alertKey, ReplayAlertRecord::sourceMode)
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple(
                "458101:LOW_QNH_TERRAIN_CAUTION:EKCH", ReplayMode.AS_RECOMPUTED));

    // Removed: ALTITUDE_CAP_ROSKILDE (ceiling raised from 1400 ft to 1600 ft)
    assertThat(diff.removedAlerts())
        .extracting(ReplayAlertRecord::alertKey, ReplayAlertRecord::sourceMode)
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple(
                "458101:ALTITUDE_CAP_ROSKILDE:EKRK", ReplayMode.AS_SEEN));

    // Changed: APPROACHING_EKCH_CTR now triggers 60,000 ms earlier at 5.0 NM instead of 3.0 NM
    assertThat(diff.changedAlerts()).hasSize(1);
    AlertTimingShift shift = diff.changedAlerts().getFirst();
    assertThat(shift.asSeen().alertKey()).isEqualTo("458101:APPROACHING_EKCH_CTR:EKCH");
    assertThat(shift.deltaMs()).isEqualTo(-60_000L);
    assertThat(shift.severityChanged()).isFalse();

    // Unchanged: ENTRY_EKCH_CTR triggers at the exact same timestamp
    assertThat(diff.unchangedAlerts())
        .extracting(ReplayAlertRecord::alertKey)
        .containsExactly("458101:ENTRY_EKCH_CTR:EKCH");
  }

  @Test
  @DisplayName("3.1.3: comparison service rejects mismatched ReplayMode tags")
  void rejectsMismatchedReplayModeTags() {
    ReplaySession session = buildScenarioS3Session();

    // Rule evaluator erroneously returning AS_SEEN instead of AS_RECOMPUTED must fail fast
    ReplayAlertRuleEvaluator badEvaluator =
        (positions, version) ->
            List.of(
                new ReplayAlertRecord(
                    "458101:FAKE:EKCH",
                    "FAKE",
                    "WARNING",
                    "458101",
                    T0.plusSeconds(10),
                    "wrong mode",
                    version,
                    ReplayMode.AS_SEEN));

    assertThatThrownBy(
            () ->
                comparisonService.compare(
                    session, "rules-2026-12", "rules-2027-01", this::extractAsSeen, badEvaluator))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Expected ReplayMode AS_RECOMPUTED");
  }

  /**
   * Builds a Scenario S3 recording (Roskilde -> Kastrup on a 990 hPa day) containing both position
   * reports and the original AS_SEEN alerts emitted under rules-2026-12.
   */
  private ReplaySession buildScenarioS3Session() {
    List<RecordedSurveillanceEvent> events = new ArrayList<>();
    // T+0s: 6.0 NM from EKCH CTR, 1450 ft corrected altitude (exceeds 1400 ft baseline cap)
    events.add(pos("p1", T0, 6.0, 1450.0));
    events.add(
        alert(
            "a1",
            T0,
            "458101:ALTITUDE_CAP_ROSKILDE:EKRK",
            "ALTITUDE_CAP_ROSKILDE",
            "ADVISORY"));

    // T+60s: 4.8 NM from EKCH CTR, 1300 ft
    events.add(pos("p2", T0.plusSeconds(60), 4.8, 1300.0));

    // T+120s: 2.8 NM from EKCH CTR, 1250 ft -> baseline APPROACHING (<= 3.0 NM)
    events.add(pos("p3", T0.plusSeconds(120), 2.8, 1250.0));
    events.add(
        alert(
            "a2",
            T0.plusSeconds(120),
            "458101:APPROACHING_EKCH_CTR:EKCH",
            "APPROACHING_EKCH_CTR",
            "WARNING"));

    // T+180s: 0.0 NM (inside EKCH CTR), 1150 ft -> baseline ENTRY (<= 0.0 NM)
    events.add(pos("p4", T0.plusSeconds(180), 0.0, 1150.0));
    events.add(
        alert(
            "a3",
            T0.plusSeconds(180),
            "458101:ENTRY_EKCH_CTR:EKCH",
            "ENTRY_EKCH_CTR",
            "CRITICAL"));

    return new ReplaySession(
        "rpl-s6-kastrup", T0, T0.plus(Duration.ofMinutes(10)), events, OPEN, (dest, env) -> {});
  }

  private static RecordedSurveillanceEvent pos(String id, Instant t, double distNm, double altFt) {
    return new RecordedSurveillanceEvent(
        id,
        RecordedEventType.POSITION_REPORT,
        t,
        "458101",
        "{\"distNm\":" + distNm + ",\"correctedAltFt\":" + altFt + "}",
        "helitrack-simulator",
        OPEN);
  }

  private static RecordedSurveillanceEvent alert(
      String id, Instant t, String alertKey, String alertType, String severity) {
    return new RecordedSurveillanceEvent(
        id,
        RecordedEventType.ALERT_EVENT,
        t,
        "458101",
        "{\"alertKey\":\""
            + alertKey
            + "\",\"alertType\":\""
            + alertType
            + "\",\"severity\":\""
            + severity
            + "\"}",
        "alert-engine",
        OPEN);
  }

  private ReplayAlertRecord extractAsSeen(
      RecordedSurveillanceEvent evt, String baselineRuleVersion) {
    String payload = evt.payloadJson();
    String key = matchGroup(KEY_PATTERN, payload);
    String type = matchGroup(TYPE_PATTERN, payload);
    String sev = matchGroup(SEV_PATTERN, payload);
    return new ReplayAlertRecord(
        key,
        type,
        sev,
        evt.subjectId(),
        evt.occurredAt(),
        "As-seen " + type,
        baselineRuleVersion,
        ReplayMode.AS_SEEN);
  }

  private ReplayAlertRuleEvaluator thresholdEvaluator(
      double approachNm, double entryNm, double corridorCapFt, double lowQnhFloorFt) {
    return (positions, ruleVersion) -> {
      List<ReplayAlertRecord> out = new ArrayList<>();
      boolean approachFired = false;
      boolean entryFired = false;
      boolean capFired = false;
      boolean lowQnhFired = false;

      for (RecordedSurveillanceEvent pos : positions) {
        double distNm = Double.parseDouble(matchGroup(DIST_NM_PATTERN, pos.payloadJson()));
        double altFt = Double.parseDouble(matchGroup(ALT_FT_PATTERN, pos.payloadJson()));

        if (!capFired && altFt > corridorCapFt) {
          capFired = true;
          out.add(
              new ReplayAlertRecord(
                  pos.subjectId() + ":ALTITUDE_CAP_ROSKILDE:EKRK",
                  "ALTITUDE_CAP_ROSKILDE",
                  "ADVISORY",
                  pos.subjectId(),
                  pos.occurredAt(),
                  "Corrected altitude " + altFt + " ft > " + corridorCapFt + " ft",
                  ruleVersion,
                  ReplayMode.AS_RECOMPUTED));
        }
        if (!approachFired && distNm <= approachNm) {
          approachFired = true;
          out.add(
              new ReplayAlertRecord(
                  pos.subjectId() + ":APPROACHING_EKCH_CTR:EKCH",
                  "APPROACHING_EKCH_CTR",
                  "WARNING",
                  pos.subjectId(),
                  pos.occurredAt(),
                  "Distance " + distNm + " NM <= " + approachNm + " NM",
                  ruleVersion,
                  ReplayMode.AS_RECOMPUTED));
        }
        if (!entryFired && distNm <= entryNm) {
          entryFired = true;
          out.add(
              new ReplayAlertRecord(
                  pos.subjectId() + ":ENTRY_EKCH_CTR:EKCH",
                  "ENTRY_EKCH_CTR",
                  "CRITICAL",
                  pos.subjectId(),
                  pos.occurredAt(),
                  "Entered EKCH CTR",
                  ruleVersion,
                  ReplayMode.AS_RECOMPUTED));
        }
        if (!lowQnhFired && altFt <= lowQnhFloorFt) {
          lowQnhFired = true;
          out.add(
              new ReplayAlertRecord(
                  pos.subjectId() + ":LOW_QNH_TERRAIN_CAUTION:EKCH",
                  "LOW_QNH_TERRAIN_CAUTION",
                  "WARNING",
                  pos.subjectId(),
                  pos.occurredAt(),
                  "Corrected altitude " + altFt + " ft <= " + lowQnhFloorFt + " ft",
                  ruleVersion,
                  ReplayMode.AS_RECOMPUTED));
        }
      }
      return out;
    };
  }

  private static String matchGroup(Pattern pattern, String input) {
    Matcher m = pattern.matcher(input);
    if (!m.find()) {
      throw new IllegalArgumentException("Pattern " + pattern + " not found in " + input);
    }
    return m.group(1);
  }
}
