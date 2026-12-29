package dk.helitrack.adapter.in.opensky;

import java.time.Instant;
import java.util.Objects;

/**
 * Immutable operator-visible status snapshot of a live surveillance feed (Sub-Task 1.3.5,
 * HT-ING-02).
 */
public record FeedHealthSnapshot(
    String feedId,
    FeedHealthState state,
    int consecutiveFailures,
    long totalSuccesses,
    long totalFailures,
    Instant lastSuccessAt,
    Instant lastFailureAt,
    Long secondsSinceLastSuccess,
    String lastError,
    Instant evaluatedAt) {

  public FeedHealthSnapshot {
    if (feedId == null || feedId.isBlank()) {
      throw new IllegalArgumentException("feedId must not be blank");
    }
    Objects.requireNonNull(state, "state must not be null");
    Objects.requireNonNull(evaluatedAt, "evaluatedAt must not be null");
  }

  public boolean isStale() {
    return state == FeedHealthState.STALE;
  }
}
