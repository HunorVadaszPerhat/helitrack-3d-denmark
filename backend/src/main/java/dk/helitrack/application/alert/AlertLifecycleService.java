package dk.helitrack.application.alert;

import dk.helitrack.domain.alert.AlertCategory;
import dk.helitrack.domain.alert.AlertSeverity;
import dk.helitrack.domain.alert.AlertState;
import dk.helitrack.domain.alert.OperationalAlert;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe alert life-cycle manager handling {@code RAISED -> ACKNOWLEDGED -> CLEARED /
 * SUPPRESSED} transitions, {@code HT-PRD-03} timestamp recording, and automatic escalation of
 * unacknowledged {@code CRITICAL} alerts (Sub-Task 2.7.5).
 */
public class AlertLifecycleService {

  /** Default window before an unacknowledged CRITICAL alert escalates (30 seconds). */
  public static final Duration DEFAULT_CRITICAL_ESCALATION_AFTER = Duration.ofSeconds(30);

  private final Duration criticalEscalationAfter;
  private final Map<String, OperationalAlert> alertsById = new ConcurrentHashMap<>();

  public AlertLifecycleService() {
    this(DEFAULT_CRITICAL_ESCALATION_AFTER);
  }

  public AlertLifecycleService(Duration criticalEscalationAfter) {
    Objects.requireNonNull(criticalEscalationAfter, "criticalEscalationAfter must not be null");
    if (criticalEscalationAfter.isNegative() || criticalEscalationAfter.isZero()) {
      throw new IllegalArgumentException("criticalEscalationAfter must be > 0");
    }
    this.criticalEscalationAfter = criticalEscalationAfter;
  }

  /**
   * Raises a new operational alert (or returns the existing open alert for the same {@code
   * correlationKey} to avoid duplicate alert flooding).
   */
  public OperationalAlert raise(
      String correlationKey,
      AlertCategory category,
      AlertSeverity severity,
      String reason,
      Map<String, String> causingValues,
      Instant raisedAt) {
    Objects.requireNonNull(correlationKey, "correlationKey must not be null");
    Objects.requireNonNull(severity, "severity must not be null");
    Objects.requireNonNull(raisedAt, "raisedAt must not be null");

    Optional<OperationalAlert> existingOpen =
        alertsById.values().stream()
            .filter(a -> a.correlationKey().equals(correlationKey) && a.isOpen())
            .findFirst();
    if (existingOpen.isPresent()) {
      return existingOpen.get();
    }

    String id = "ALT-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    OperationalAlert alert =
        new OperationalAlert(
            id,
            correlationKey,
            category,
            severity,
            AlertState.RAISED,
            severity.defaultSoundCue(),
            reason,
            causingValues,
            raisedAt,
            null,
            null,
            null,
            null,
            null,
            false,
            null,
            0);
    alertsById.put(id, alert);
    return alert;
  }

  /** Acknowledges an open alert and records {@code acknowledgedAt} ({@code HT-PRD-03}). */
  public Optional<OperationalAlert> acknowledge(String alertId, String operatorId, Instant at) {
    return Optional.ofNullable(
        alertsById.computeIfPresent(alertId, (id, existing) -> existing.acknowledge(operatorId, at)));
  }

  /** Clears an alert and records {@code clearedAt} ({@code HT-PRD-03}). */
  public Optional<OperationalAlert> clear(String alertId, Instant at) {
    return Optional.ofNullable(
        alertsById.computeIfPresent(alertId, (id, existing) -> existing.clear(at)));
  }

  /** Suppresses an alert with an explicit reason and timestamp. */
  public Optional<OperationalAlert> suppress(String alertId, String reason, Instant at) {
    return Optional.ofNullable(
        alertsById.computeIfPresent(alertId, (id, existing) -> existing.suppress(reason, at)));
  }

  /**
   * Checks all unacknowledged {@code CRITICAL} alerts and escalates any that have remained {@code
   * RAISED} for at least {@link #criticalEscalationAfter}.
   */
  public List<OperationalAlert> checkEscalations(Instant now) {
    Objects.requireNonNull(now, "now must not be null");
    List<OperationalAlert> newlyEscalated = new ArrayList<>();

    for (String id : alertsById.keySet()) {
      alertsById.computeIfPresent(
          id,
          (key, alert) -> {
            if (alert.state() == AlertState.RAISED
                && alert.severity().escalatesWhenUnacknowledged()
                && !alert.escalated()) {
              Duration age = Duration.between(alert.raisedAt(), now);
              if (age.compareTo(criticalEscalationAfter) >= 0) {
                OperationalAlert escalated = alert.escalate(now);
                newlyEscalated.add(escalated);
                return escalated;
              }
            }
            return alert;
          });
    }

    newlyEscalated.sort(Comparator.comparing(OperationalAlert::raisedAt));
    return newlyEscalated;
  }

  public Optional<OperationalAlert> findById(String alertId) {
    return Optional.ofNullable(alertsById.get(alertId));
  }

  public List<OperationalAlert> listOpen() {
    return alertsById.values().stream()
        .filter(OperationalAlert::isOpen)
        .sorted(Comparator.comparing(OperationalAlert::raisedAt).reversed())
        .toList();
  }

  public List<OperationalAlert> listAll() {
    return alertsById.values().stream()
        .sorted(Comparator.comparing(OperationalAlert::raisedAt).reversed())
        .toList();
  }

  public void clearAll() {
    alertsById.clear();
  }
}
