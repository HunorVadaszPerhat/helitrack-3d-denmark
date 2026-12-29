package dk.helitrack.adapter.in.opensky;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Thread-safe OAuth2 bearer token manager for OpenSky Network (Sub-Task 1.3.1).
 *
 * <p>Design guarantees:
 *
 * <ul>
 *   <li>Shares a single cached {@link OAuthAccessToken} across all threads via a lock-free {@code
 *       volatile} fast path.
 *   <li>Proactively refreshes before expiry ({@code refreshMargin}, default 2 minutes ahead of the
 *       30-minute OpenSky TTL) so live polling never hits a 401 expiry cliff.
 *   <li>Coalesces concurrent refresh calls through a single-flight {@link ReentrantLock} so virtual
 *       threads never trigger a token-endpoint thundering herd.
 *   <li>Emits Micrometer counters, timers, and a remaining-TTL gauge on every refresh attempt.
 * </ul>
 */
public class OpenSkyTokenManager implements OpenSkyTokenProvider {

  public static final String METRIC_TOKEN_REFRESH = "helitrack.opensky.oauth.token.refresh";
  public static final String METRIC_TOKEN_INVALIDATION =
      "helitrack.opensky.oauth.token.invalidation";
  public static final String METRIC_TOKEN_FETCH_DURATION =
      "helitrack.opensky.oauth.token.fetch.duration";
  public static final String METRIC_TOKEN_REMAINING_SECONDS =
      "helitrack.opensky.oauth.token.remaining.seconds";

  private static final Logger log = LoggerFactory.getLogger(OpenSkyTokenManager.class);

  private final OpenSkyTokenClient tokenClient;
  private final Duration refreshMargin;
  private final Clock clock;
  private final ReentrantLock refreshLock = new ReentrantLock();

  private final Counter refreshSuccessCounter;
  private final Counter refreshFailureCounter;
  private final Counter invalidationCounter;
  private final Timer fetchSuccessTimer;
  private final Timer fetchFailureTimer;

  private volatile OAuthAccessToken cachedToken;

  public OpenSkyTokenManager(
      OpenSkyTokenClient tokenClient,
      Duration refreshMargin,
      MeterRegistry meterRegistry,
      Clock clock) {
    this.tokenClient = Objects.requireNonNull(tokenClient, "tokenClient must not be null");
    this.refreshMargin = Objects.requireNonNull(refreshMargin, "refreshMargin must not be null");
    Objects.requireNonNull(meterRegistry, "meterRegistry must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");

    if (refreshMargin.isNegative()) {
      throw new IllegalArgumentException("refreshMargin must not be negative");
    }

    this.refreshSuccessCounter =
        Counter.builder(METRIC_TOKEN_REFRESH)
            .description("Total OpenSky OAuth2 token refresh attempts by outcome")
            .tag("outcome", "success")
            .register(meterRegistry);

    this.refreshFailureCounter =
        Counter.builder(METRIC_TOKEN_REFRESH)
            .description("Total OpenSky OAuth2 token refresh attempts by outcome")
            .tag("outcome", "failure")
            .register(meterRegistry);

    this.invalidationCounter =
        Counter.builder(METRIC_TOKEN_INVALIDATION)
            .description("Total OpenSky OAuth2 cached token invalidations")
            .register(meterRegistry);

    this.fetchSuccessTimer =
        Timer.builder(METRIC_TOKEN_FETCH_DURATION)
            .description("Latency of OpenSky OAuth2 token endpoint requests by outcome")
            .tag("outcome", "success")
            .register(meterRegistry);

    this.fetchFailureTimer =
        Timer.builder(METRIC_TOKEN_FETCH_DURATION)
            .description("Latency of OpenSky OAuth2 token endpoint requests by outcome")
            .tag("outcome", "failure")
            .register(meterRegistry);

    Gauge.builder(METRIC_TOKEN_REMAINING_SECONDS, this, OpenSkyTokenManager::remainingTokenSeconds)
        .description("Remaining lifetime in seconds of the cached OpenSky OAuth2 access token")
        .baseUnit("seconds")
        .register(meterRegistry);
  }

  @Override
  public String getAccessToken() {
    // Fast path: lock-free read when the shared token is still outside its early-refresh window.
    Instant now = clock.instant();
    OAuthAccessToken current = cachedToken;
    if (current != null && !current.needsRefresh(now)) {
      return current.tokenValue();
    }

    // Slow path: single-flight refresh so concurrent threads share one token exchange.
    refreshLock.lock();
    try {
      now = clock.instant();
      current = cachedToken;
      if (current != null && !current.needsRefresh(now)) {
        return current.tokenValue();
      }

      OAuthAccessToken refreshed = fetchNewToken(now);
      cachedToken = refreshed;
      return refreshed.tokenValue();
    } catch (OpenSkyTokenException ex) {
      if (current != null && !current.isExpired(clock.instant())) {
        log.warn(
            "Proactive OpenSky OAuth2 token refresh failed; retaining still-valid token until {}",
            current.expiresAt());
        return current.tokenValue();
      }
      throw ex;
    } finally {
      refreshLock.unlock();
    }
  }

  @Override
  public void invalidate(String rejectedToken) {
    if (rejectedToken == null || rejectedToken.isBlank()) {
      return;
    }
    refreshLock.lock();
    try {
      if (cachedToken != null && cachedToken.tokenValue().equals(rejectedToken)) {
        cachedToken = null;
        invalidationCounter.increment();
        log.info("Invalidated cached OpenSky OAuth2 token on explicit rejection");
      }
    } finally {
      refreshLock.unlock();
    }
  }

  /** Returns the remaining lifetime of the cached token in seconds, or {@code 0} when absent. */
  public double remainingTokenSeconds() {
    OAuthAccessToken current = cachedToken;
    if (current == null) {
      return 0.0;
    }
    return current.remainingSeconds(clock.instant());
  }

  private OAuthAccessToken fetchNewToken(Instant requestStartedAt) {
    long startNanos = System.nanoTime();
    try {
      // Anchor issuedAt to request start so network latency can never overstate token expiry.
      OpenSkyTokenClient.OAuthTokenResponse response =
          tokenClient.requestClientCredentialsToken();
      OAuthAccessToken token =
          OAuthAccessToken.fromExpiresIn(
              response.accessToken(), response.expiresInSeconds(), requestStartedAt, refreshMargin);

      fetchSuccessTimer.record(System.nanoTime() - startNanos, TimeUnit.NANOSECONDS);
      refreshSuccessCounter.increment();
      log.info(
          "Acquired OpenSky OAuth2 access token (expiresAt={}, refreshAt={})",
          token.expiresAt(),
          token.refreshAt());
      return token;
    } catch (RuntimeException ex) {
      fetchFailureTimer.record(System.nanoTime() - startNanos, TimeUnit.NANOSECONDS);
      refreshFailureCounter.increment();
      if (ex instanceof OpenSkyTokenException tokenEx) {
        throw tokenEx;
      }
      throw new OpenSkyTokenException("Unexpected error acquiring OpenSky OAuth2 token", ex);
    }
  }
}
