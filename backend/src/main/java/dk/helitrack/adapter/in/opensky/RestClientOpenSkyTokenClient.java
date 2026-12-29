package dk.helitrack.adapter.in.opensky;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.Objects;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Spring {@link RestClient} implementation of the OpenSky Network OAuth2 client-credentials token
 * exchange (Sub-Task 1.3.1).
 */
public class RestClientOpenSkyTokenClient implements OpenSkyTokenClient {

  private final RestClient restClient;
  private final OpenSkyOAuthProperties properties;

  public RestClientOpenSkyTokenClient(RestClient restClient, OpenSkyOAuthProperties properties) {
    this.restClient = Objects.requireNonNull(restClient, "restClient must not be null");
    this.properties = Objects.requireNonNull(properties, "properties must not be null");
  }

  @Override
  public OAuthTokenResponse requestClientCredentialsToken() {
    if (!properties.hasCredentials()) {
      throw new OpenSkyTokenException(
          "OpenSky OAuth2 credentials are not configured: set OPENSKY_CLIENT_ID and mount"
              + " opensky_client_secret.secret");
    }

    MultiValueMap<String, String> formBody = new LinkedMultiValueMap<>();
    formBody.add("grant_type", "client_credentials");
    formBody.add("client_id", properties.clientId());
    formBody.add("client_secret", properties.clientSecret());

    try {
      TokenEndpointPayload payload =
          restClient
              .post()
              .uri(properties.tokenUri())
              .contentType(MediaType.APPLICATION_FORM_URLENCODED)
              .accept(MediaType.APPLICATION_JSON)
              .body(formBody)
              .retrieve()
              .body(TokenEndpointPayload.class);

      if (payload == null) {
        throw new OpenSkyTokenException("OpenSky token endpoint returned an empty response body");
      }
      long expiresIn = payload.expiresIn() != null ? payload.expiresIn() : 0L;
      return new OAuthTokenResponse(payload.accessToken(), expiresIn, payload.tokenType());
    } catch (OpenSkyTokenException ex) {
      throw ex;
    } catch (RestClientResponseException ex) {
      // Log only HTTP status code; never embed credentials or raw auth payloads in exception text.
      throw new OpenSkyTokenException(
          "OpenSky OAuth2 token request rejected with HTTP status " + ex.getStatusCode().value(),
          ex);
    } catch (RestClientException ex) {
      throw new OpenSkyTokenException(
          "OpenSky OAuth2 token request failed due to transport or parsing error", ex);
    }
  }

  /** Minimal RFC 6749 token payload projection for the OpenSky OIDC token endpoint. */
  private record TokenEndpointPayload(
      @JsonProperty("access_token") String accessToken,
      @JsonProperty("expires_in") Long expiresIn,
      @JsonProperty("token_type") String tokenType) {}
}
