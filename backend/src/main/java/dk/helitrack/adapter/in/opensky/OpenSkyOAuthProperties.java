package dk.helitrack.adapter.in.opensky;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration for the OpenSky Network OAuth2 client-credentials token flow (Sub-Task 1.3.1).
 *
 * <p>Secrets are injected from file-mounted configtree files at runtime and redacted in {@link
 * #toString()} so credentials never appear in diagnostic logs.
 */
@ConfigurationProperties(prefix = "helitrack.opensky.oauth")
public record OpenSkyOAuthProperties(
    URI tokenUri,
    String clientId,
    String clientSecret,
    Duration refreshMargin,
    Duration connectTimeout,
    Duration readTimeout) {

  public static final URI DEFAULT_TOKEN_URI =
      URI.create(
          "https://auth.opensky-network.org/auth/realms/opensky-network/protocol/openid-connect/token");
  public static final Duration DEFAULT_REFRESH_MARGIN = Duration.ofMinutes(2);
  public static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(5);
  public static final Duration DEFAULT_READ_TIMEOUT = Duration.ofSeconds(10);

  public OpenSkyOAuthProperties {
    tokenUri = tokenUri != null ? tokenUri : DEFAULT_TOKEN_URI;
    clientId = clientId != null ? clientId.trim() : "";
    clientSecret = clientSecret != null ? clientSecret.trim() : "";
    refreshMargin = refreshMargin != null ? refreshMargin : DEFAULT_REFRESH_MARGIN;
    connectTimeout = connectTimeout != null ? connectTimeout : DEFAULT_CONNECT_TIMEOUT;
    readTimeout = readTimeout != null ? readTimeout : DEFAULT_READ_TIMEOUT;

    if (!tokenUri.isAbsolute()) {
      throw new IllegalArgumentException("helitrack.opensky.oauth.token-uri must be absolute");
    }
    if (refreshMargin.isNegative()) {
      throw new IllegalArgumentException(
          "helitrack.opensky.oauth.refresh-margin must not be negative");
    }
    if (connectTimeout.isZero() || connectTimeout.isNegative()) {
      throw new IllegalArgumentException(
          "helitrack.opensky.oauth.connect-timeout must be positive");
    }
    if (readTimeout.isZero() || readTimeout.isNegative()) {
      throw new IllegalArgumentException("helitrack.opensky.oauth.read-timeout must be positive");
    }
  }

  /** Returns true when both client ID and client secret are non-blank. */
  public boolean hasCredentials() {
    return !clientId.isBlank() && !clientSecret.isBlank();
  }

  @Override
  public String toString() {
    return "OpenSkyOAuthProperties[tokenUri="
        + tokenUri
        + ", clientId="
        + (clientId.isBlank() ? "<unset>" : clientId)
        + ", clientSecret=[REDACTED]"
        + ", refreshMargin="
        + refreshMargin
        + ", connectTimeout="
        + connectTimeout
        + ", readTimeout="
        + readTimeout
        + "]";
  }
}
