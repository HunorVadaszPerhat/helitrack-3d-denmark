package dk.helitrack.adapter.in.opensky;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Tracks the operational health of the OpenSky live surveillance feed (Sub-Task 1.3.5, HT-ING-02).
 *
 * <p>Marks the feed {@link FeedHealthState#STALE} as soon as either:
 *
 * <ul>
 *   <li>{@code consecutiveFailures >= staleFailureThreshold} (default {@code 3} consecutive failed
 *       polls, fulfilling {@code HT-ING-02}), or
 *   <li>elapsed time since the last successful poll reaches {@code staleAfter} (default {@code 90
 *       s}).
 * </ul>
 *
 * <p>Recovers automatically to {@link FeedHealthState#HEALTHY} on the next successful poll without
 * restarting the service.
 */
public class OpenSkyFeedHealthMonitor {

  public static final String METRIC_FEED_STALE = "helitrack.opensky.feed.stale";
  public static final String METRIC_CONSECUTIVE_FAILURES =
      "helitrack.opensky.feed.consecutive_failures";
  public static final String METRIC_FEED_AGE_SECONDS = "helitrack.opensky.feed.age.seconds";

  private static final Logger log = LoggerFactory.getLogger(OpenSkyFeedHealthMonitor.class);

  private final String feedId;
  private final int staleFailureThreshold;
  private final Duration staleAfter;
  private final Clock clock;
  private final ReentrantLock lock = new ReentrantLock();

  private int consecutiveFailures;
  private long totalSuccesses;
  private long totalFailures;
  private Instant lastSuccessAt;
  private Instant lastFailureAt;
  private String lastError;

  public OpenSkyFeedHealthMonitor(
      String feedId,
      int staleFailureThreshold,
      Duration staleAfter,
      MeterRegistry meterRegistry,
      Clock clock) {
    if (feedId == null || feedId.isBlank()) {
      throw new IllegalArgumentException("feedId must not be blank");
    }
    if (staleFailureThreshold <= 0) {
      throw new IllegalArgumentException(
          "staleFailureThreshold must be positive: " + staleFailureThreshold);
    }
    Objects.requireNonNull(staleAfter, "staleAfter must not be null");
    if (staleAfter.isZero() || staleAfter.isNegative()) {
      throw new IllegalArgumentException("staleAfter must be positive");
    }
    Objects.requireNonNull(meterRegistry, "meterRegistry must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");

    this.feedId = feedId.trim();
    this.staleFailureThreshold = staleFailureThreshold;
    this.staleAfter = staleAfter;

    Gauge.builder(METRIC_FEED_STALE, this, monitor -> monitor.snapshot().isStale() ? 1.0 : 0.0)
        .description("1 when the OpenSky feed is STALE, 0 otherwise")
        .tag("feed", this.feedId)
        .register(meterRegistry);

    Gauge.builder(
            METRIC_CONSECUTIVE_FAILURES, this, monitor -> monitor.snapshot().consecutiveFailures())
        .description("Consecutive failed OpenSky poll count")
        .tag("feed", this.feedId)
        .register(meterRegistry);

    Gauge.builder(METRIC_FEED_AGE_SECONDS, this, OpenSkyFeedHealthMonitor::ageSecondsGauge)
        .description("Seconds since the last successful OpenSky poll, or -1 if never polled")
        .baseUnit("seconds")
        .tag("feed", this.feedId)
        .register(meterRegistry);
  }

  /** Records a successful poll and immediately recovers the feed to {@link FeedHealthState#HEALTHY}. */
  public void recordSuccess(Instant observedAt) {
    Objects.requireNonNull(observedAt, "observedAt must not be null");
    lock.lock();
    try {
      FeedHealthState previous = evaluateStateLocked(observedAt);
      this.consecutiveFailures = 0;
      this.totalSuccesses++;
      this.lastSuccessAt = observedAt;
      this.lastError = null;
      if (previous == FeedHealthState.DEGRADED || previous == FeedHealthState.STALE) {
        log.info("Surveillance feed '{}' recovered from {} to HEALTHY", feedId, previous);
      }
    } finally {
      lock.unlock();
    }
  }

  /** Records a failed poll and transitions to DEGRADED or STALE when thresholds are reached. */
  public void recordFailure(Instant failedAt, String errorMessage) {
    Objects.requireNonNull(failedAt, "failedAt must not be null");
    lock.lock();
    try {
      FeedHealthState previous = evaluateStateLocked(failedAt);
      this.consecutiveFailures++;
      this.totalFailures++;
      this.lastFailureAt = failedAt;
      this.lastError =
          (errorMessage == null || errorMessage.isBlank()) ? "Unknown feed error" : errorMessage;

      FeedHealthState current = evaluateStateLocked(failedAt);
      if (current == FeedHealthState.STALE && previous != FeedHealthState.STALE) {
        log.error(
            "Surveillance feed '{}' transitioned to STALE (consecutiveFailures={}, lastError={})",
            feedId,
            consecutiveFailures,
            lastError);
      } else if (current == FeedHealthState.DEGRADED && previous != FeedHealthState.DEGRADED) {
        log.warn(
            "Surveillance feed '{}' transitioned to DEGRADED (consecutiveFailures={}/{}, lastError={})",
            feedId,
            consecutiveFailures,
            staleFailureThreshold,
            lastError);
      }
    } finally {
      lock.unlock();
    }
  }

  /** Returns the current evaluated feed health snapshot at {@code clock.instant()}. */
  public FeedHealthSnapshot snapshot() {
    lock.lock();
    try {
      Instant now = clock.instant();
      FeedHealthState state = evaluateStateLocked(now);
      Long secondsSinceSuccess =
          lastSuccessAt != null
              ? Math.max(0L, Duration.between(lastSuccessAt, now).toSeconds())
              : null;
      return new FeedHealthSnapshot(
          feedId,
          state,
          consecutiveFailures,
          totalSuccesses,
          totalFailures,
          lastSuccessAt,
          lastFailureAt,
          secondsSinceSuccess,
          lastError,
          now);
    } finally {
      lock.unlock();
    }
  }

  private FeedHealthState evaluateStateLocked(Instant now) {
    if (consecutiveFailures >= staleFailureThreshold) {
      return FeedHealthState.STALE;
    }
    if (lastSuccessAt != null) {
      Duration age = Duration.between(lastSuccessAt, now);
      if (age.compareTo(staleAfter) >= 0) {
        return FeedHealthState.STALE;
      }
    }
    if (consecutiveFailures > 0) {
      return FeedHealthState.DEGRADED;
    }
    if (lastSuccessAt != null) {
      return FeedHealthState.HEALTHY;
    }
    return FeedHealthState.IDLE;
  }

  private double ageSecondsGauge() {
    Long seconds = snapshot().secondsSinceLastSuccess();
    return seconds != null ? seconds.doubleValue() : -1.0;
  }
}
