package dk.helitrack.adapter.in.opensky;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Immutable cached OAuth2 bearer token with explicit issue, proactive refresh, and expiry instants.
 *
 * <p>The raw bearer token is redacted from {@link #toString()} so tokens are never written to logs
 * or exception traces.
 */
public record OAuthAccessToken(
    String tokenValue, Instant issuedAt, Instant refreshAt, Instant expiresAt) {

  public OAuthAccessToken {
    if (tokenValue == null || tokenValue.isBlank()) {
      throw new IllegalArgumentException("OAuth access token value must not be blank");
    }
    Objects.requireNonNull(issuedAt, "issuedAt must not be null");
    Objects.requireNonNull(refreshAt, "refreshAt must not be null");
    Objects.requireNonNull(expiresAt, "expiresAt must not be null");
    if (!expiresAt.isAfter(issuedAt)) {
      throw new IllegalArgumentException("expiresAt must be strictly after issuedAt");
    }
    if (refreshAt.isAfter(expiresAt)) {
      throw new IllegalArgumentException("refreshAt must not be after expiresAt");
    }
  }

  /**
   * Builds a cached token from an OAuth2 {@code expires_in} lifetime in seconds.
   *
   * <p>If {@code refreshMargin} is greater than half of {@code expiresInSeconds}, the effective
   * early-refresh lead time is clamped to half the token lifetime so a short-lived token never
   * triggers an immediate refresh storm.
   */
  public static OAuthAccessToken fromExpiresIn(
      String tokenValue, long expiresInSeconds, Instant issuedAt, Duration refreshMargin) {
    Objects.requireNonNull(issuedAt, "issuedAt must not be null");
    Objects.requireNonNull(refreshMargin, "refreshMargin must not be null");
    if (expiresInSeconds <= 0) {
      throw new IllegalArgumentException(
          "OAuth expires_in must be positive, got: " + expiresInSeconds);
    }
    if (refreshMargin.isNegative()) {
      throw new IllegalArgumentException("refreshMargin must not be negative");
    }

    Duration lifetime = Duration.ofSeconds(expiresInSeconds);
    Duration maxSafeMargin = lifetime.dividedBy(2);
    Duration effectiveMargin =
        refreshMargin.compareTo(maxSafeMargin) > 0 ? maxSafeMargin : refreshMargin;

    Instant expiresAt = issuedAt.plus(lifetime);
    Instant refreshAt = expiresAt.minus(effectiveMargin);
    return new OAuthAccessToken(tokenValue, issuedAt, refreshAt, expiresAt);
  }

  /** Returns true once the proactive refresh window has been reached. */
  public boolean needsRefresh(Instant now) {
    Objects.requireNonNull(now, "now must not be null");
    return !now.isBefore(refreshAt);
  }

  /** Returns true once the token has reached or passed its hard expiry instant. */
  public boolean isExpired(Instant now) {
    Objects.requireNonNull(now, "now must not be null");
    return !now.isBefore(expiresAt);
  }

  /** Returns remaining whole seconds until hard expiry, or {@code 0} when expired. */
  public long remainingSeconds(Instant now) {
    Objects.requireNonNull(now, "now must not be null");
    long seconds = Duration.between(now, expiresAt).toSeconds();
    return Math.max(0L, seconds);
  }

  @Override
  public String toString() {
    return "OAuthAccessToken[issuedAt="
        + issuedAt
        + ", refreshAt="
        + refreshAt
        + ", expiresAt="
        + expiresAt
        + ", tokenValue=[REDACTED]]";
  }
}
