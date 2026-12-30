package dk.helitrack.domain.prediction;

import java.time.Duration;
import java.util.Objects;

/**
 * Configurable timing and confirmation policy for {@link TrackLifecycleManager} (Sub-Task 2.7.3).
 */
public record TrackLifecyclePolicy(
    int minUpdatesToConfirm,
    Duration coastAfter,
    Duration dropAfter,
    Duration tentativeDropAfter) {

  public static final int DEFAULT_MIN_UPDATES_TO_CONFIRM = 3;
  public static final Duration DEFAULT_COAST_AFTER = Duration.ofSeconds(15);
  public static final Duration DEFAULT_DROP_AFTER = Duration.ofSeconds(60);
  public static final Duration DEFAULT_TENTATIVE_DROP_AFTER = Duration.ofSeconds(20);

  public TrackLifecyclePolicy {
    if (minUpdatesToConfirm < 1) {
      throw new IllegalArgumentException("minUpdatesToConfirm must be >= 1");
    }
    Objects.requireNonNull(coastAfter, "coastAfter must not be null");
    Objects.requireNonNull(dropAfter, "dropAfter must not be null");
    Objects.requireNonNull(tentativeDropAfter, "tentativeDropAfter must not be null");
    if (coastAfter.isNegative() || coastAfter.isZero()) {
      throw new IllegalArgumentException("coastAfter must be > 0");
    }
    if (dropAfter.compareTo(coastAfter) <= 0) {
      throw new IllegalArgumentException("dropAfter must be strictly greater than coastAfter");
    }
    if (tentativeDropAfter.isNegative() || tentativeDropAfter.isZero()) {
      throw new IllegalArgumentException("tentativeDropAfter must be > 0");
    }
  }

  public static TrackLifecyclePolicy defaultPolicy() {
    return new TrackLifecyclePolicy(
        DEFAULT_MIN_UPDATES_TO_CONFIRM,
        DEFAULT_COAST_AFTER,
        DEFAULT_DROP_AFTER,
        DEFAULT_TENTATIVE_DROP_AFTER);
  }
}
