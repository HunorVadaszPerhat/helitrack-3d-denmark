package dk.helitrack.adapter.in.messaging;

import java.time.Duration;
import java.util.Objects;

/**
 * Bounded retry configuration for per-record decode/validation failures before isolating a poison
 * message to the dead-letter topic (Sub-Task 2.1.4, HT-EVT-03).
 */
public record RetryPolicy(int maxAttempts, Duration backoff) {

  /** Default bounded policy: 3 attempts with 100 ms backoff (~200 ms worst-case, well under 5 s). */
  public static final RetryPolicy DEFAULT = new RetryPolicy(3, Duration.ofMillis(100));

  public RetryPolicy {
    if (maxAttempts < 1) {
      throw new IllegalArgumentException("maxAttempts must be >= 1");
    }
    Objects.requireNonNull(backoff, "backoff must not be null");
    if (backoff.isNegative()) {
      throw new IllegalArgumentException("backoff must not be negative");
    }
  }
}
