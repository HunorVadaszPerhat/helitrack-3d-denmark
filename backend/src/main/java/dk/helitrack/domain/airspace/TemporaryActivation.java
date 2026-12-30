package dk.helitrack.domain.airspace;

import java.time.Instant;
import java.util.Objects;

/**
 * Time-bounded temporary activation window for an airspace volume (Sub-Task 2.5.6).
 *
 * <p>Uses half-open interval semantics {@code [activeFrom, activeUntil)} in UTC: the area is active
 * at {@code activeFrom} and deactivates immediately at {@code activeUntil}.
 */
public record TemporaryActivation(
    String id,
    String designator,
    ActivationSource source,
    Instant activeFrom,
    Instant activeUntil,
    VerticalLimit lowerLimit,
    VerticalLimit upperLimit,
    String reason,
    String rawNotam) {

  public TemporaryActivation {
    if (id == null || id.isBlank()) {
      throw new IllegalArgumentException("TemporaryActivation id must not be blank");
    }
    if (designator == null || designator.isBlank()) {
      throw new IllegalArgumentException("TemporaryActivation designator must not be blank");
    }
    designator = designator.trim().toUpperCase();
    Objects.requireNonNull(source, "source must not be null");
    Objects.requireNonNull(activeFrom, "activeFrom must not be null");
    Objects.requireNonNull(activeUntil, "activeUntil must not be null");
    if (!activeUntil.isAfter(activeFrom)) {
      throw new IllegalArgumentException(
          "activeUntil (" + activeUntil + ") must be strictly after activeFrom (" + activeFrom + ")");
    }
    if (reason == null || reason.isBlank()) {
      throw new IllegalArgumentException("TemporaryActivation reason must not be blank");
    }
  }

  /**
   * Returns {@code true} if {@code instant} falls inside the half-open activation window {@code
   * [activeFrom, activeUntil)}.
   */
  public boolean isActiveAt(Instant instant) {
    Objects.requireNonNull(instant, "instant must not be null");
    return !instant.isBefore(activeFrom) && instant.isBefore(activeUntil);
  }
}
