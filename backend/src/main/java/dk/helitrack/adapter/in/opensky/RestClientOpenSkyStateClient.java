package dk.helitrack.adapter.in.opensky;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Spring {@link RestClient} implementation of the OpenSky Network {@code /states/all} client
 * (Sub-Task 1.3.2).
 *
 * <p>Attaches the shared OAuth2 bearer token from {@link OpenSkyTokenProvider}, performs a single
 * invalidate-and-retry cycle if the provider unexpectedly returns HTTP 401, captures {@code
 * X-Rate-Limit-Remaining} and {@code X-Rate-Limit-Retry-After-Seconds}, and maps positional state
 * arrays through {@link OpenSkyStateVectorMapper}.
 */
public class RestClientOpenSkyStateClient implements OpenSkyStateClient {

  public static final String HEADER_RATE_LIMIT_REMAINING = "X-Rate-Limit-Remaining";
  public static final String HEADER_RATE_LIMIT_RETRY_AFTER = "X-Rate-Limit-Retry-After-Seconds";

  private static final Logger log = LoggerFactory.getLogger(RestClientOpenSkyStateClient.class);

  private final RestClient restClient;
  private final OpenSkyTokenProvider tokenProvider;
  private final OpenSkyStateVectorMapper mapper;
  private final OpenSkyApiProperties properties;
  private final Clock clock;

  public RestClientOpenSkyStateClient(
      RestClient restClient,
      OpenSkyTokenProvider tokenProvider,
      OpenSkyStateVectorMapper mapper,
      OpenSkyApiProperties properties,
      Clock clock) {
    this.restClient = Objects.requireNonNull(restClient, "restClient must not be null");
    this.tokenProvider = Objects.requireNonNull(tokenProvider, "tokenProvider must not be null");
    this.mapper = Objects.requireNonNull(mapper, "mapper must not be null");
    this.properties = Objects.requireNonNull(properties, "properties must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  @Override
  public OpenSkyPollResult fetchStates() {
    return fetchStates(properties.boundingBox());
  }

  @Override
  public OpenSkyPollResult fetchStates(GeoBoundingBox boundingBox) {
    Objects.requireNonNull(boundingBox, "boundingBox must not be null");
    URI requestUri = buildStatesUri(boundingBox);

    String bearerToken = tokenProvider.getAccessToken();
    try {
      return executeAndMap(requestUri, bearerToken);
    } catch (RestClientResponseException ex) {
      if (ex.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()) {
        // Defensive single retry in case the provider revoked a token ahead of its nominal 30m TTL.
        log.warn("OpenSky /states/all returned HTTP 401; invalidating token and retrying once");
        tokenProvider.invalidate(bearerToken);
        String refreshedToken = tokenProvider.getAccessToken();
        try {
          return executeAndMap(requestUri, refreshedToken);
        } catch (RestClientResponseException retryEx) {
          throw translateHttpError(retryEx);
        } catch (RestClientException retryEx) {
          throw new OpenSkyApiException(
              "OpenSky /states/all retry failed due to transport or parsing error", retryEx);
        }
      }
      throw translateHttpError(ex);
    } catch (RestClientException ex) {
      throw new OpenSkyApiException(
          "OpenSky /states/all request failed due to transport or parsing error", ex);
    }
  }

  private OpenSkyPollResult executeAndMap(URI requestUri, String bearerToken) {
    ResponseEntity<RawStatesEnvelope> entity =
        restClient
            .get()
            .uri(requestUri)
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + bearerToken)
            .accept(MediaType.APPLICATION_JSON)
            .retrieve()
            .toEntity(RawStatesEnvelope.class);

    Instant receivedAt = clock.instant();
    RawStatesEnvelope envelope = entity.getBody();
    if (envelope == null) {
      throw new OpenSkyApiException("OpenSky /states/all returned an empty response body");
    }

    OptionalInt remaining = parseOptionalIntHeader(entity.getHeaders(), HEADER_RATE_LIMIT_REMAINING);
    return mapper.mapEnvelope(envelope.time(), envelope.states(), receivedAt, remaining);
  }

  private URI buildStatesUri(GeoBoundingBox box) {
    UriComponentsBuilder builder =
        UriComponentsBuilder.fromUri(properties.baseUrl())
            .path("/states/all")
            .queryParam("lamin", box.minLatitude())
            .queryParam("lomin", box.minLongitude())
            .queryParam("lamax", box.maxLatitude())
            .queryParam("lomax", box.maxLongitude());
    if (properties.extended()) {
      builder.queryParam("extended", 1);
    }
    return builder.build(true).toUri();
  }

  private static OpenSkyApiException translateHttpError(RestClientResponseException ex) {
    int status = ex.getStatusCode().value();
    if (status == HttpStatus.TOO_MANY_REQUESTS.value()) {
      Duration retryAfter = parseRetryAfterDuration(ex.getResponseHeaders());
      return new OpenSkyRateLimitException(
          "OpenSky /states/all rate limit exceeded (HTTP 429)", retryAfter, ex);
    }
    return new OpenSkyApiException(
        "OpenSky /states/all rejected request with HTTP status " + status, status, ex);
  }

  private static OptionalInt parseOptionalIntHeader(HttpHeaders headers, String headerName) {
    if (headers == null) {
      return OptionalInt.empty();
    }
    String raw = headers.getFirst(headerName);
    if (raw == null || raw.isBlank()) {
      return OptionalInt.empty();
    }
    try {
      return OptionalInt.of(Integer.parseInt(raw.trim()));
    } catch (NumberFormatException ex) {
      log.debug("Ignoring unparseable integer header {}: '{}'", headerName, raw);
      return OptionalInt.empty();
    }
  }

  private static Duration parseRetryAfterDuration(HttpHeaders headers) {
    OptionalInt openSkySeconds = parseOptionalIntHeader(headers, HEADER_RATE_LIMIT_RETRY_AFTER);
    if (openSkySeconds.isPresent() && openSkySeconds.getAsInt() >= 0) {
      return Duration.ofSeconds(openSkySeconds.getAsInt());
    }
    OptionalInt standardSeconds = parseOptionalIntHeader(headers, HttpHeaders.RETRY_AFTER);
    if (standardSeconds.isPresent() && standardSeconds.getAsInt() >= 0) {
      return Duration.ofSeconds(standardSeconds.getAsInt());
    }
    return null;
  }

  /** Deserialization envelope for OpenSky {@code /states/all} JSON payload. */
  record RawStatesEnvelope(Long time, List<List<Object>> states) {}
}
