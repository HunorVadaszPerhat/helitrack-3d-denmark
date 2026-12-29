package dk.helitrack.adapter.in.opensky;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Resilience and feed-health configuration for the OpenSky surveillance adapter (Sub-Task 1.3.5,
 * HT-ING-02).
 */
@ConfigurationProperties(prefix = "helitrack.opensky.resilience")
public record OpenSkyResilienceProperties(
    long maxRetries,
    Duration initialDelay,
    Duration jitter,
    double multiplier,
    Duration maxDelay,
    Duration retryTimeout,
    int staleFailureThreshold,
    Duration staleAfter) {

  public static final long DEFAULT_MAX_RETRIES = 2L;
  public static final Duration DEFAULT_INITIAL_DELAY = Duration.ofMillis(250);
  public static final Duration DEFAULT_JITTER = Duration.ofMillis(100);
  public static final double DEFAULT_MULTIPLIER = 2.0;
  public static final Duration DEFAULT_MAX_DELAY = Duration.ofSeconds(2);
  public static final Duration DEFAULT_RETRY_TIMEOUT = Duration.ofSeconds(5);
  public static final int DEFAULT_STALE_FAILURE_THRESHOLD = 3;
  public static final Duration DEFAULT_STALE_AFTER = Duration.ofSeconds(90);

  public OpenSkyResilienceProperties {
    initialDelay = initialDelay != null ? initialDelay : DEFAULT_INITIAL_DELAY;
    jitter = jitter != null ? jitter : DEFAULT_JITTER;
    multiplier = multiplier > 0.0 ? multiplier : DEFAULT_MULTIPLIER;
    maxDelay = maxDelay != null ? maxDelay : DEFAULT_MAX_DELAY;
    retryTimeout = retryTimeout != null ? retryTimeout : DEFAULT_RETRY_TIMEOUT;
    staleFailureThreshold =
        staleFailureThreshold > 0 ? staleFailureThreshold : DEFAULT_STALE_FAILURE_THRESHOLD;
    staleAfter = staleAfter != null ? staleAfter : DEFAULT_STALE_AFTER;

    if (maxRetries < 0) {
      throw new IllegalArgumentException(
          "helitrack.opensky.resilience.max-retries must not be negative");
    }
    if (initialDelay.isZero() || initialDelay.isNegative()) {
      throw new IllegalArgumentException(
          "helitrack.opensky.resilience.initial-delay must be positive");
    }
    if (jitter.isNegative()) {
      throw new IllegalArgumentException(
          "helitrack.opensky.resilience.jitter must not be negative");
    }
    if (maxDelay.compareTo(initialDelay) < 0) {
      throw new IllegalArgumentException(
          "helitrack.opensky.resilience.max-delay must be >= initial-delay");
    }
    if (retryTimeout.isNegative()) {
      throw new IllegalArgumentException(
          "helitrack.opensky.resilience.retry-timeout must not be negative");
    }
    if (staleAfter.isZero() || staleAfter.isNegative()) {
      throw new IllegalArgumentException(
          "helitrack.opensky.resilience.stale-after must be positive");
    }
  }
}
