package dk.helitrack.adapter.in.opensky;

import java.nio.file.Path;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration for the OpenSky credit-budgeted polling scheduler (Sub-Task 1.3.3, HT-ING-01).
 */
@ConfigurationProperties(prefix = "helitrack.opensky.scheduler")
public record OpenSkySchedulerProperties(
    boolean enabled,
    int dailyQuota,
    double maxQuotaFraction,
    double throttleRemainingFraction,
    Duration baseInterval,
    int minThrottledMultiplier,
    Duration defaultRetryAfter,
    Path stateFile) {

  public static final int DEFAULT_DAILY_QUOTA = 4_000;
  public static final double DEFAULT_MAX_QUOTA_FRACTION = 0.90;
  public static final double DEFAULT_THROTTLE_REMAINING_FRACTION = 0.30;
  public static final Duration DEFAULT_BASE_INTERVAL = Duration.ofSeconds(30);
  public static final int DEFAULT_MIN_THROTTLED_MULTIPLIER = 2;
  public static final Duration DEFAULT_RETRY_AFTER = Duration.ofMinutes(5);

  public OpenSkySchedulerProperties {
    dailyQuota = dailyQuota > 0 ? dailyQuota : DEFAULT_DAILY_QUOTA;
    maxQuotaFraction = maxQuotaFraction > 0.0 ? maxQuotaFraction : DEFAULT_MAX_QUOTA_FRACTION;
    throttleRemainingFraction =
        throttleRemainingFraction > 0.0
            ? throttleRemainingFraction
            : DEFAULT_THROTTLE_REMAINING_FRACTION;
    baseInterval = baseInterval != null ? baseInterval : DEFAULT_BASE_INTERVAL;
    minThrottledMultiplier =
        minThrottledMultiplier > 0 ? minThrottledMultiplier : DEFAULT_MIN_THROTTLED_MULTIPLIER;
    defaultRetryAfter = defaultRetryAfter != null ? defaultRetryAfter : DEFAULT_RETRY_AFTER;
    stateFile =
        stateFile != null
            ? stateFile
            : Path.of(System.getProperty("java.io.tmpdir"), "helitrack-opensky-budget.properties");

    if (maxQuotaFraction <= 0.0 || maxQuotaFraction > 1.0) {
      throw new IllegalArgumentException(
          "helitrack.opensky.scheduler.max-quota-fraction must be in (0.0, 1.0]");
    }
    if (throttleRemainingFraction <= 0.0 || throttleRemainingFraction >= 1.0) {
      throw new IllegalArgumentException(
          "helitrack.opensky.scheduler.throttle-remaining-fraction must be in (0.0, 1.0)");
    }
    if (baseInterval.isZero() || baseInterval.isNegative()) {
      throw new IllegalArgumentException(
          "helitrack.opensky.scheduler.base-interval must be positive");
    }
    if (defaultRetryAfter.isZero() || defaultRetryAfter.isNegative()) {
      throw new IllegalArgumentException(
          "helitrack.opensky.scheduler.default-retry-after must be positive");
    }
  }

  /**
   * Maximum credits permitted per UTC day while staying strictly within the configured quota cap.
   */
  public int maxUsableCreditsPerDay() {
    int cap = (int) Math.floor(dailyQuota * maxQuotaFraction);
    // Keep strictly below 90% when maxQuotaFraction == 0.90 (e.g., 3599 of 4000 -> 89.975%).
    return Math.max(1, Math.min(cap, dailyQuota) - 1);
  }

  /** Remaining-credit level at or below which proactive slowdown engages. */
  public int throttleRemainingCreditsThreshold() {
    return (int) Math.ceil(dailyQuota * throttleRemainingFraction);
  }
}
