package dk.helitrack.domain.replay;

import java.util.Objects;

/**
 * Captures a matched alert whose severity or trigger timestamp changed between {@link
 * ReplayMode#AS_SEEN} and {@link ReplayMode#AS_RECOMPUTED} (Sub-Task 3.1.3).
 */
public record AlertTimingShift(
    ReplayAlertRecord asSeen,
    ReplayAlertRecord asRecomputed,
    long deltaMs,
    boolean severityChanged) {

  public AlertTimingShift {
    Objects.requireNonNull(asSeen, "asSeen must not be null");
    Objects.requireNonNull(asRecomputed, "asRecomputed must not be null");
    if (!asSeen.alertKey().equals(asRecomputed.alertKey())) {
      throw new IllegalArgumentException(
          "AlertTimingShift requires matching alertKey: "
              + asSeen.alertKey()
              + " vs "
              + asRecomputed.alertKey());
    }
  }
}
