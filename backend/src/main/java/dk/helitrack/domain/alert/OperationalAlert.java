package dk.helitrack.domain.alert;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable operational alert record capturing severity, audio cue, plain-English reason, the exact
 * values that caused the alert, escalation state, and full {@code HT-PRD-03} audit timestamps
 * ({@code raisedAt}, {@code acknowledgedAt}, {@code clearedAt}) (Sub-Task 2.7.5).
 */
public record OperationalAlert(
    String id,
    String correlationKey,
    AlertCategory category,
    AlertSeverity severity,
    AlertState state,
    String soundCue,
    String reason,
    Map<String, String> causingValues,
    Instant raisedAt,
    Instant acknowledgedAt,
    String acknowledgedBy,
    Instant clearedAt,
    Instant suppressedAt,
    String suppressionReason,
    boolean escalated,
    Instant escalatedAt,
    int escalationLevel) {

  public static final String ESCALATED_SOUND_CUE = "ALARM_ESCALATED";

  public OperationalAlert {
    if (id == null || id.isBlank()) {
      throw new IllegalArgumentException("Alert id must not be blank");
    }
    if (correlationKey == null || correlationKey.isBlank()) {
      throw new IllegalArgumentException("Alert correlationKey must not be blank");
    }
    Objects.requireNonNull(category, "category must not be null");
    Objects.requireNonNull(severity, "severity must not be null");
    Objects.requireNonNull(state, "state must not be null");
    if (soundCue == null || soundCue.isBlank()) {
      throw new IllegalArgumentException("soundCue must not be blank");
    }
    if (reason == null || reason.isBlank()) {
      throw new IllegalArgumentException("reason must not be blank");
    }
    Objects.requireNonNull(causingValues, "causingValues must not be null");
    if (causingValues.isEmpty()) {
      throw new IllegalArgumentException(
          "Every alert must record at least one causing value (2.7.5)");
    }
    causingValues = Collections.unmodifiableMap(new LinkedHashMap<>(causingValues));
    Objects.requireNonNull(raisedAt, "raisedAt must not be null");
    if (escalationLevel < 0) {
      throw new IllegalArgumentException("escalationLevel must be >= 0");
    }
  }

  /** Returns {@code true} if the alert is still open ({@code RAISED} or {@code ACKNOWLEDGED}). */
  public boolean isOpen() {
    return state == AlertState.RAISED || state == AlertState.ACKNOWLEDGED;
  }

  public OperationalAlert acknowledge(String operatorId, Instant at) {
    if (operatorId == null || operatorId.isBlank()) {
      throw new IllegalArgumentException("operatorId must not be blank");
    }
    Objects.requireNonNull(at, "at must not be null");
    if (state == AlertState.CLEARED || state == AlertState.SUPPRESSED) {
      throw new IllegalStateException("Cannot acknowledge a " + state + " alert: " + id);
    }
    return new OperationalAlert(
        id,
        correlationKey,
        category,
        severity,
        AlertState.ACKNOWLEDGED,
        soundCue,
        reason,
        causingValues,
        raisedAt,
        at,
        operatorId.trim(),
        clearedAt,
        suppressedAt,
        suppressionReason,
        escalated,
        escalatedAt,
        escalationLevel);
  }

  public OperationalAlert clear(Instant at) {
    Objects.requireNonNull(at, "at must not be null");
    return new OperationalAlert(
        id,
        correlationKey,
        category,
        severity,
        AlertState.CLEARED,
        "NONE",
        reason,
        causingValues,
        raisedAt,
        acknowledgedAt,
        acknowledgedBy,
        at,
        suppressedAt,
        suppressionReason,
        escalated,
        escalatedAt,
        escalationLevel);
  }

  public OperationalAlert suppress(String suppressReason, Instant at) {
    if (suppressReason == null || suppressReason.isBlank()) {
      throw new IllegalArgumentException("suppressReason must not be blank");
    }
    Objects.requireNonNull(at, "at must not be null");
    if (state == AlertState.CLEARED) {
      throw new IllegalStateException("Cannot suppress an already CLEARED alert: " + id);
    }
    return new OperationalAlert(
        id,
        correlationKey,
        category,
        severity,
        AlertState.SUPPRESSED,
        "NONE",
        reason,
        causingValues,
        raisedAt,
        acknowledgedAt,
        acknowledgedBy,
        clearedAt,
        at,
        suppressReason.trim(),
        escalated,
        escalatedAt,
        escalationLevel);
  }

  public OperationalAlert escalate(Instant at) {
    Objects.requireNonNull(at, "at must not be null");
    return new OperationalAlert(
        id,
        correlationKey,
        category,
        severity,
        state,
        ESCALATED_SOUND_CUE,
        reason,
        causingValues,
        raisedAt,
        acknowledgedAt,
        acknowledgedBy,
        clearedAt,
        suppressedAt,
        suppressionReason,
        true,
        at,
        escalationLevel + 1);
  }
}
