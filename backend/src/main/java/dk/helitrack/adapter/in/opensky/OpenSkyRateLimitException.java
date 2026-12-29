package dk.helitrack.adapter.in.opensky;

import java.time.Duration;
import java.util.Optional;

/**
 * Raised when OpenSky responds with HTTP 429 Too Many Requests, preserving the provider's {@code
 * X-Rate-Limit-Retry-After-Seconds} guidance for the credit-budget scheduler (Sub-Task 1.3.3).
 */
public class OpenSkyRateLimitException extends OpenSkyApiException {

  private final Duration retryAfter;

  public OpenSkyRateLimitException(String message, Duration retryAfter, Throwable cause) {
    super(message, 429, cause);
    this.retryAfter = retryAfter;
  }

  /** Returns the provider-supplied retry delay when the header was present and valid. */
  public Optional<Duration> retryAfter() {
    return Optional.ofNullable(retryAfter);
  }
}
