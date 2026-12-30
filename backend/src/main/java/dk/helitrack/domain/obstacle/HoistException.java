package dk.helitrack.domain.obstacle;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Approved, time-limited hoist exception muting obstacle clearance alerts for ONE specific aircraft
 * at ONE specific wind turbine (Sub-Task 2.6.4; {@code HT-OBS-03}).
 *
 * <p>Safety invariants enforced at construction:
 * <ul>
 *   <li>Single aircraft ({@code icao24}) and single turbine ({@code turbineGsrnId}) only — wildcards
 *       ({@code *}) and multi-value lists ({@code ,}) are refused.
 *   <li>Finite half-open validity window {@code [validFrom, expiresAt)} capped at {@link
 *       #MAX_DURATION} (2 hours) so an exception always ends automatically by itself.
 * </ul>
 */
public record HoistException(
    String id,
    String icao24,
    String turbineGsrnId,
    Instant validFrom,
    Instant expiresAt,
    String approvedBy,
    String reason) {

  /** Maximum permitted duration for a single hoist exception (2 hours). */
  public static final Duration MAX_DURATION = Duration.ofHours(2);

  public HoistException {
    if (id == null || id.isBlank()) {
      throw new IllegalArgumentException("HoistException id must not be blank");
    }
    icao24 = validateSingleIdentifier("icao24", icao24).toUpperCase();
    turbineGsrnId = validateSingleIdentifier("turbineGsrnId", turbineGsrnId);
    Objects.requireNonNull(validFrom, "validFrom must not be null");
    Objects.requireNonNull(expiresAt, "expiresAt must not be null");
    if (!expiresAt.isAfter(validFrom)) {
      throw new IllegalArgumentException(
          "expiresAt (" + expiresAt + ") must be strictly after validFrom (" + validFrom + ")");
    }
    Duration duration = Duration.between(validFrom, expiresAt);
    if (duration.compareTo(MAX_DURATION) > 0) {
      throw new IllegalArgumentException(
          "Hoist exception duration ("
              + duration
              + ") exceeds maximum allowed ("
              + MAX_DURATION
              + ")");
    }
    if (approvedBy == null || approvedBy.isBlank()) {
      throw new IllegalArgumentException("approvedBy must not be blank");
    }
    approvedBy = approvedBy.trim();
    if (reason == null || reason.isBlank()) {
      throw new IllegalArgumentException("reason must not be blank");
    }
    reason = reason.trim();
  }

  /**
   * Returns {@code true} if and only if this exception matches the exact {@code candidateIcao24},
   * the exact {@code candidateTurbineGsrnId}, and {@code at} falls inside {@code [validFrom,
   * expiresAt)}.
   */
  public boolean covers(String candidateIcao24, String candidateTurbineGsrnId, Instant at) {
    Objects.requireNonNull(at, "at must not be null");
    if (candidateIcao24 == null
        || candidateIcao24.isBlank()
        || candidateTurbineGsrnId == null
        || candidateTurbineGsrnId.isBlank()) {
      return false;
    }
    return icao24.equals(candidateIcao24.trim().toUpperCase())
        && turbineGsrnId.equals(candidateTurbineGsrnId.trim())
        && isActiveAt(at);
  }

  /** Returns {@code true} if {@code at} lies inside the half-open window {@code [validFrom, expiresAt)}. */
  public boolean isActiveAt(Instant at) {
    Objects.requireNonNull(at, "at must not be null");
    return !at.isBefore(validFrom) && at.isBefore(expiresAt);
  }

  private static String validateSingleIdentifier(String field, String value) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException(field + " must not be blank");
    }
    String trimmed = value.trim();
    if (trimmed.contains("*") || trimmed.contains(",") || trimmed.contains(" ")) {
      throw new IllegalArgumentException(
          field + " must identify exactly one target (wildcards/lists forbidden): " + value);
    }
    return trimmed;
  }
}
