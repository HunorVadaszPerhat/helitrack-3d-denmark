package dk.helitrack.adapter.in.opensky;

/**
 * Low-level HTTP transport contract for requesting an OAuth2 client-credentials token from OpenSky
 * Network's OpenID Connect token endpoint.
 */
@FunctionalInterface
public interface OpenSkyTokenClient {

  /** Exchanges configured client credentials for a new bearer access token response. */
  OAuthTokenResponse requestClientCredentialsToken();

  /** Validated token response returned by the OpenSky OIDC token endpoint. */
  record OAuthTokenResponse(String accessToken, long expiresInSeconds, String tokenType) {
    public OAuthTokenResponse {
      if (accessToken == null || accessToken.isBlank()) {
        throw new OpenSkyTokenException("OpenSky token response did not contain a valid access_token");
      }
      if (expiresInSeconds <= 0) {
        throw new OpenSkyTokenException(
            "OpenSky token response contained non-positive expires_in: " + expiresInSeconds);
      }
      tokenType = (tokenType == null || tokenType.isBlank()) ? "Bearer" : tokenType;
    }

    @Override
    public String toString() {
      return "OAuthTokenResponse[tokenType="
          + tokenType
          + ", expiresInSeconds="
          + expiresInSeconds
          + ", accessToken=[REDACTED]]";
    }
  }
}
