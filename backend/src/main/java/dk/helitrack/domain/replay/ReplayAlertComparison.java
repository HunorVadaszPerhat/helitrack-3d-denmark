package dk.helitrack.domain.replay;

import java.util.List;
import java.util.Objects;

/**
 * Structured diff between historical {@link ReplayMode#AS_SEEN} alerts and {@link
 * ReplayMode#AS_RECOMPUTED} alerts produced by running current rules over old surveillance data
 * (Sub-Task 3.1.3; Scenario S6).
 */
public record ReplayAlertComparison(
    String sessionId,
    String baselineRuleVersion,
    String recomputedRuleVersion,
    List<ReplayAlertRecord> asSeenAlerts,
    List<ReplayAlertRecord> recomputedAlerts,
    List<ReplayAlertRecord> addedAlerts,
    List<ReplayAlertRecord> removedAlerts,
    List<AlertTimingShift> changedAlerts,
    List<ReplayAlertRecord> unchangedAlerts) {

  public ReplayAlertComparison {
    if (sessionId == null || sessionId.isBlank()) {
      throw new IllegalArgumentException("sessionId must not be blank");
    }
    if (baselineRuleVersion == null || baselineRuleVersion.isBlank()) {
      throw new IllegalArgumentException("baselineRuleVersion must not be blank");
    }
    if (recomputedRuleVersion == null || recomputedRuleVersion.isBlank()) {
      throw new IllegalArgumentException("recomputedRuleVersion must not be blank");
    }
    asSeenAlerts = List.copyOf(Objects.requireNonNull(asSeenAlerts, "asSeenAlerts must not be null"));
    recomputedAlerts =
        List.copyOf(Objects.requireNonNull(recomputedAlerts, "recomputedAlerts must not be null"));
    addedAlerts = List.copyOf(Objects.requireNonNull(addedAlerts, "addedAlerts must not be null"));
    removedAlerts =
        List.copyOf(Objects.requireNonNull(removedAlerts, "removedAlerts must not be null"));
    changedAlerts =
        List.copyOf(Objects.requireNonNull(changedAlerts, "changedAlerts must not be null"));
    unchangedAlerts =
        List.copyOf(Objects.requireNonNull(unchangedAlerts, "unchangedAlerts must not be null"));
  }

  public boolean hasDifferences() {
    return !addedAlerts.isEmpty() || !removedAlerts.isEmpty() || !changedAlerts.isEmpty();
  }
}
