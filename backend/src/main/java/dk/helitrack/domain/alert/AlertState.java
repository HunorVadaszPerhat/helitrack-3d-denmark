package dk.helitrack.domain.alert;

/** Life-cycle state of an operational alert (Sub-Task 2.7.5; {@code HT-PRD-03}). */
public enum AlertState {
  /** Newly triggered alert awaiting operator acknowledgement. */
  RAISED,
  /** Seen and acknowledged by an operator (stops further escalation). */
  ACKNOWLEDGED,
  /** Underlying hazard resolved; closed with clearedAt timestamp. */
  CLEARED,
  /** Muted by an approved exception or explicit operator suppression. */
  SUPPRESSED
}
