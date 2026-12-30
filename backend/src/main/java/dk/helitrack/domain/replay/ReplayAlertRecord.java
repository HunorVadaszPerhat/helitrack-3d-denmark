package dk.helitrack.domain.replay;

import java.time.Instant;
import java.util.Objects;

/**
 * Normalized alert representation used to compare historical {@link ReplayMode#AS_SEEN} alerts
 * against {@link ReplayMode#AS_RECOMPUTED} alerts produced by current rules (Sub-Task 3.1.3).
 */
public record ReplayAlertRecord(
    String alertKey,
    String alertType,
    String severity,
    String subjectId,
    Instant occurredAt,
    String summary,
    String ruleVersion,
    ReplayMode sourceMode) {

  public ReplayAlertRecord {
    if (alertKey == null || alertKey.isBlank()) {
      throw new IllegalArgumentException("alertKey must not be blank");
    }
    if (alertType == null || alertType.isBlank()) {
      throw new IllegalArgumentException("alertType must not be blank");
    }
    if (severity == null || severity.isBlank()) {
      throw new IllegalArgumentException("severity must not be blank");
    }
    if (subjectId == null || subjectId.isBlank()) {
      throw new IllegalArgumentException("subjectId must not be blank");
    }
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
    if (summary == null || summary.isBlank()) {
      throw new IllegalArgumentException("summary must not be blank");
    }
    if (ruleVersion == null || ruleVersion.isBlank()) {
      throw new IllegalArgumentException("ruleVersion must not be blank");
    }
    Objects.requireNonNull(sourceMode, "sourceMode must not be null");
  }
}
