package dk.helitrack.application.replay;

import dk.helitrack.domain.replay.AlertTimingShift;
import dk.helitrack.domain.replay.RecordedEventType;
import dk.helitrack.domain.replay.RecordedSurveillanceEvent;
import dk.helitrack.domain.replay.ReplayAlertComparison;
import dk.helitrack.domain.replay.ReplayAlertRecord;
import dk.helitrack.domain.replay.ReplayMode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Dual-mode replay comparison service ("As seen, and as recomputed"; Sub-Task 3.1.3; Scenario S6).
 *
 * <p>Extracts the exact alerts that were originally displayed to the operator ({@link
 * ReplayMode#AS_SEEN}), evaluates today's rules over the same historical surveillance stream
 * ({@link ReplayMode#AS_RECOMPUTED}), and computes a clear diff of added, removed, changed
 * (severity or timing shift), and unchanged alerts.
 */
public final class ReplayComparisonService {

  public static final long DEFAULT_TIMING_TOLERANCE_MS = 100L;

  /**
   * Compares {@code AS_SEEN} vs {@code AS_RECOMPUTED} alerts for an existing {@link ReplaySession}
   * using the default 100 ms timing tolerance.
   */
  public ReplayAlertComparison compare(
      ReplaySession session,
      String baselineRuleVersion,
      String recomputedRuleVersion,
      ReplayAlertExtractor asSeenExtractor,
      ReplayAlertRuleEvaluator ruleEvaluator) {
    Objects.requireNonNull(session, "session must not be null");
    return compare(
        session.sessionId(),
        session.recordedEvents(),
        baselineRuleVersion,
        recomputedRuleVersion,
        asSeenExtractor,
        ruleEvaluator,
        DEFAULT_TIMING_TOLERANCE_MS);
  }

  /**
   * Compares {@code AS_SEEN} vs {@code AS_RECOMPUTED} alerts over a chronological list of recorded
   * events.
   */
  public ReplayAlertComparison compare(
      String sessionId,
      List<RecordedSurveillanceEvent> recordedEvents,
      String baselineRuleVersion,
      String recomputedRuleVersion,
      ReplayAlertExtractor asSeenExtractor,
      ReplayAlertRuleEvaluator ruleEvaluator,
      long timingToleranceMs) {
    Objects.requireNonNull(recordedEvents, "recordedEvents must not be null");
    Objects.requireNonNull(asSeenExtractor, "asSeenExtractor must not be null");
    Objects.requireNonNull(ruleEvaluator, "ruleEvaluator must not be null");
    if (timingToleranceMs < 0) {
      throw new IllegalArgumentException("timingToleranceMs must be >= 0");
    }

    List<RecordedSurveillanceEvent> alertEvents = new ArrayList<>();
    List<RecordedSurveillanceEvent> surveillanceEvents = new ArrayList<>();
    for (RecordedSurveillanceEvent evt : recordedEvents) {
      if (evt.type() == RecordedEventType.ALERT_EVENT) {
        alertEvents.add(evt);
      } else {
        surveillanceEvents.add(evt);
      }
    }

    List<ReplayAlertRecord> asSeenAlerts =
        alertEvents.stream()
            .map(evt -> enforceMode(asSeenExtractor.extract(evt, baselineRuleVersion), ReplayMode.AS_SEEN))
            .sorted(Comparator.comparing(ReplayAlertRecord::occurredAt).thenComparing(ReplayAlertRecord::alertKey))
            .toList();

    List<ReplayAlertRecord> recomputedAlerts =
        ruleEvaluator.evaluate(List.copyOf(surveillanceEvents), recomputedRuleVersion).stream()
            .map(rec -> enforceMode(rec, ReplayMode.AS_RECOMPUTED))
            .sorted(Comparator.comparing(ReplayAlertRecord::occurredAt).thenComparing(ReplayAlertRecord::alertKey))
            .toList();

    // Index by stable alertKey (preserving chronological order for deterministic diff output)
    Map<String, ReplayAlertRecord> seenByKey = new LinkedHashMap<>();
    for (ReplayAlertRecord seen : asSeenAlerts) {
      seenByKey.putIfAbsent(seen.alertKey(), seen);
    }

    Map<String, ReplayAlertRecord> recomputedByKey = new LinkedHashMap<>();
    for (ReplayAlertRecord recomp : recomputedAlerts) {
      recomputedByKey.putIfAbsent(recomp.alertKey(), recomp);
    }

    List<ReplayAlertRecord> added = new ArrayList<>();
    List<ReplayAlertRecord> removed = new ArrayList<>();
    List<AlertTimingShift> changed = new ArrayList<>();
    List<ReplayAlertRecord> unchanged = new ArrayList<>();

    for (ReplayAlertRecord recomp : recomputedByKey.values()) {
      ReplayAlertRecord seen = seenByKey.get(recomp.alertKey());
      if (seen == null) {
        added.add(recomp);
      } else {
        long deltaMs = Duration.between(seen.occurredAt(), recomp.occurredAt()).toMillis();
        boolean severityChanged = !seen.severity().equals(recomp.severity());
        if (severityChanged || Math.abs(deltaMs) > timingToleranceMs) {
          changed.add(new AlertTimingShift(seen, recomp, deltaMs, severityChanged));
        } else {
          unchanged.add(seen);
        }
      }
    }

    for (ReplayAlertRecord seen : seenByKey.values()) {
      if (!recomputedByKey.containsKey(seen.alertKey())) {
        removed.add(seen);
      }
    }

    return new ReplayAlertComparison(
        sessionId,
        baselineRuleVersion,
        recomputedRuleVersion,
        asSeenAlerts,
        recomputedAlerts,
        added,
        removed,
        changed,
        unchanged);
  }

  private static ReplayAlertRecord enforceMode(ReplayAlertRecord record, ReplayMode expectedMode) {
    Objects.requireNonNull(record, "alert record must not be null");
    if (record.sourceMode() != expectedMode) {
      throw new IllegalArgumentException(
          "Expected ReplayMode " + expectedMode + " but got " + record.sourceMode()
              + " for alertKey=" + record.alertKey());
    }
    return record;
  }
}
