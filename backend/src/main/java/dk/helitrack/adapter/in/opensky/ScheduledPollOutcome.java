package dk.helitrack.adapter.in.opensky;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Outcome of one invocation of {@link OpenSkyCreditBudgetScheduler#pollIfDue()} (Sub-Task 1.3.3).
 */
public record ScheduledPollOutcome(
    Status status,
    Optional<OpenSkyPollResult> pollResult,
    Instant nextEligiblePollAt,
    CreditBudgetSnapshot budget) {

  public enum Status {
    /** A poll ran against OpenSky and returned a validated {@link OpenSkyPollResult}. */
    EXECUTED,
    /** Skipped because the active pacing interval has not elapsed yet. */
    SKIPPED_INTERVAL,
    /** Skipped because a previous HTTP 429 {@code Retry-After} pause is still active. */
    PAUSED_RATE_LIMIT,
    /** Skipped because spending another poll would cross the daily quota safety ceiling. */
    PAUSED_QUOTA_CAP,
    /** OpenSky returned HTTP 429; polling is now paused for the stated retry-after duration. */
    RATE_LIMITED,
    /** The poll attempt failed due to a non-429 API or token error. */
    FAILED
  }

  public ScheduledPollOutcome {
    Objects.requireNonNull(status, "status must not be null");
    pollResult = pollResult != null ? pollResult : Optional.empty();
    Objects.requireNonNull(budget, "budget must not be null");
  }
}
