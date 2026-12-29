package dk.helitrack.adapter.in.opensky;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Immutable snapshot of the OpenSky daily credit budget and active pacing/pause state, persisted
 * across service restarts to guarantee {@code HT-ING-01}.
 */
public record CreditBudgetSnapshot(
    LocalDate utcDay,
    int dailyQuota,
    int spentCreditsToday,
    int remainingCredits,
    Instant lastPollAt,
    Instant nextEligiblePollAt,
    Instant pausedUntil,
    Duration currentInterval) {

  public CreditBudgetSnapshot {
    Objects.requireNonNull(utcDay, "utcDay must not be null");
    if (dailyQuota <= 0) {
      throw new IllegalArgumentException("dailyQuota must be positive: " + dailyQuota);
    }
    spentCreditsToday = Math.max(0, spentCreditsToday);
    remainingCredits = Math.max(0, remainingCredits);
    Objects.requireNonNull(currentInterval, "currentInterval must not be null");
    if (currentInterval.isZero() || currentInterval.isNegative()) {
      throw new IllegalArgumentException("currentInterval must be positive");
    }
  }

  /** Fresh budget state at the start of a UTC day. */
  public static CreditBudgetSnapshot freshForDay(
      LocalDate utcDay, int dailyQuota, Duration baseInterval) {
    return new CreditBudgetSnapshot(utcDay, dailyQuota, 0, dailyQuota, null, null, null, baseInterval);
  }

  /** Fraction of the daily quota consumed (either locally spent or externally consumed). */
  public double quotaUsedFraction() {
    int effectiveSpent = Math.max(spentCreditsToday, dailyQuota - remainingCredits);
    return (double) effectiveSpent / (double) dailyQuota;
  }

  /** Returns true when a 429 Retry-After pause is still active at {@code now}. */
  public boolean isRateLimitPausedAt(Instant now) {
    return pausedUntil != null && now.isBefore(pausedUntil);
  }
}
