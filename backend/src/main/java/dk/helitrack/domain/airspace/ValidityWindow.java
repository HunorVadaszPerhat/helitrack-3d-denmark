package dk.helitrack.domain.airspace;

import java.time.LocalDate;
import java.util.Objects;

/**
 * AIRAC validity window for a versioned airspace volume (Sub-Task 2.5.1; {@code HT-AIR-03}).
 *
 * <p>Half-open date interval {@code [effectiveFrom, effectiveUntil)} where {@code effectiveUntil ==
 * null} indicates the volume remains valid until superseded by a subsequent AIRAC cycle.
 */
public record ValidityWindow(
    String airacCycle, LocalDate effectiveFrom, LocalDate effectiveUntil) {

  public ValidityWindow {
    if (airacCycle == null || airacCycle.isBlank()) {
      throw new IllegalArgumentException("airacCycle must not be blank");
    }
    Objects.requireNonNull(effectiveFrom, "effectiveFrom must not be null");
    if (effectiveUntil != null && !effectiveUntil.isAfter(effectiveFrom)) {
      throw new IllegalArgumentException(
          "effectiveUntil (" + effectiveUntil + ") must be after effectiveFrom (" + effectiveFrom + ")");
    }
  }

  /** Returns {@code true} if this version is valid on {@code date}. */
  public boolean isValidOn(LocalDate date) {
    Objects.requireNonNull(date, "date must not be null");
    return !date.isBefore(effectiveFrom)
        && (effectiveUntil == null || date.isBefore(effectiveUntil));
  }
}
