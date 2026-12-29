package dk.helitrack.adapter.in.opensky;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Verifies Sub-Task 1.3.1 (Token handling): OAuth2 client-credentials flow, proactive refresh
 * before the 30-minute OpenSky TTL, thread-safe sharing across Java 25 virtual threads, Micrometer
 * refresh metrics, and zero HTTP 401 responses across a simulated two-hour polling run.
 */
class OpenSkyTokenHandlingTest {

  private static final String TEST_CLIENT_ID = "helitrack-dk-test";
  private static final String TEST_CLIENT_CREDENTIAL = "local-unit-test-credential-value";
  private static final long OPENSKY_TOKEN_TTL_SECONDS = 1_800L; // 30 minutes
  private static final Duration REFRESH_MARGIN = Duration.ofMinutes(2);

  private MutableClock clock;
  private SimpleMeterRegistry meterRegistry;
  private MockOpenSkyServer mockServer;
  private OpenSkyOAuthProperties properties;
  private OpenSkyTokenManager tokenManager;

  @BeforeEach
  void setUp() throws IOException {
    clock = new MutableClock(Instant.parse("2026-12-29T08:00:00Z"));
    meterRegistry = new SimpleMeterRegistry();
    mockServer = new MockOpenSkyServer(clock);
    mockServer.start();

    properties =
        new OpenSkyOAuthProperties(
            mockServer.tokenUri(),
            TEST_CLIENT_ID,
            TEST_CLIENT_CREDENTIAL,
            REFRESH_MARGIN,
            Duration.ofSeconds(3),
            Duration.ofSeconds(5));

    RestClient restClient =
        RestClient.builder()
            .requestFactory(
                new JdkClientHttpRequestFactory(
                    HttpClient.newBuilder().connectTimeout(properties.connectTimeout()).build()))
            .build();
    RestClientOpenSkyTokenClient tokenClient =
        new RestClientOpenSkyTokenClient(restClient, properties);
    tokenManager =
        new OpenSkyTokenManager(tokenClient, properties.refreshMargin(), meterRegistry, clock);
  }

  @AfterEach
  void tearDown() {
    mockServer.stop();
  }

  @Test
  void twoHourPollingRunHasZero401ResponsesAndRecordsMetricForEveryRefresh() throws Exception {
    HttpClient apiClient = HttpClient.newHttpClient();
    int totalPolls = 0;
    int okResponses = 0;
    int unauthorizedResponses = 0;

    // Simulate 2 full hours (120 minutes) polling every 30 seconds -> 241 polls inclusive.
    for (int step = 0; step <= 240; step++) {
      String bearerToken = tokenManager.getAccessToken();

      HttpRequest request =
          HttpRequest.newBuilder(mockServer.statesUri())
              .header("Authorization", "Bearer " + bearerToken)
              .GET()
              .build();
      HttpResponse<String> response =
          apiClient.send(request, HttpResponse.BodyHandlers.ofString());

      totalPolls++;
      if (response.statusCode() == 200) {
        okResponses++;
      } else if (response.statusCode() == 401) {
        unauthorizedResponses++;
      }

      if (step < 240) {
        clock.advance(Duration.ofSeconds(30));
      }
    }

    assertThat(totalPolls).isEqualTo(241);
    assertThat(okResponses).isEqualTo(241);
    assertThat(unauthorizedResponses).isZero();

    // Tokens last 30m and refresh 2m early -> refreshes at 0m, 28m, 56m, 84m, 112m (5 total).
    assertThat(mockServer.tokenEndpointHits()).isEqualTo(5);
    assertThat(
            meterRegistry
                .get(OpenSkyTokenManager.METRIC_TOKEN_REFRESH)
                .tag("outcome", "success")
                .counter()
                .count())
        .isEqualTo(5.0);
    assertThat(
            meterRegistry
                .get(OpenSkyTokenManager.METRIC_TOKEN_REFRESH)
                .tag("outcome", "failure")
                .counter()
                .count())
        .isZero();
    assertThat(
            meterRegistry
                .get(OpenSkyTokenManager.METRIC_TOKEN_FETCH_DURATION)
                .tag("outcome", "success")
                .timer()
                .count())
        .isEqualTo(5L);

    // At t = 120m, token #5 (issued at 112m, expires at 142m) has 22m = 1320s remaining.
    assertThat(
            meterRegistry
                .get(OpenSkyTokenManager.METRIC_TOKEN_REMAINING_SECONDS)
                .gauge()
                .value())
        .isEqualTo(1_320.0);
  }

  @Test
  void sharesSingleTokenAcrossConcurrentVirtualThreadsWithoutThunderingHerd() throws Exception {
    mockServer.setTokenResponseDelayMillis(25);
    int threadCount = 32;

    // Wave 1: Cold start with 32 concurrent Java 25 virtual threads.
    Set<String> firstWaveTokens = fetchConcurrentlyOnVirtualThreads(threadCount);
    assertThat(firstWaveTokens).hasSize(1);
    assertThat(mockServer.tokenEndpointHits()).isEqualTo(1);

    // Wave 2: Jump directly to the proactive refresh boundary (t = 28m) and contend again.
    clock.advance(Duration.ofMinutes(28));
    Set<String> secondWaveTokens = fetchConcurrentlyOnVirtualThreads(threadCount);
    assertThat(secondWaveTokens).hasSize(1);
    assertThat(secondWaveTokens).isNotEqualTo(firstWaveTokens);
    assertThat(mockServer.tokenEndpointHits()).isEqualTo(2);

    assertThat(
            meterRegistry
                .get(OpenSkyTokenManager.METRIC_TOKEN_REFRESH)
                .tag("outcome", "success")
                .counter()
                .count())
        .isEqualTo(2.0);
  }

  @Test
  void retainsUnexpiredTokenWhenProactiveRefreshFailsAndFailsHardOnceExpired() {
    String initialToken = tokenManager.getAccessToken();
    assertThat(mockServer.tokenEndpointHits()).isEqualTo(1);

    // Simulate a transient IdP outage during the 2-minute early-refresh window (t = 28m30s).
    mockServer.setNextTokenHttpStatus(503);
    clock.advance(Duration.ofMinutes(28).plusSeconds(30));

    String fallbackToken = tokenManager.getAccessToken();
    assertThat(fallbackToken).isEqualTo(initialToken);
    assertThat(
            meterRegistry
                .get(OpenSkyTokenManager.METRIC_TOKEN_REFRESH)
                .tag("outcome", "failure")
                .counter()
                .count())
        .isEqualTo(1.0);

    // Once the token reaches hard expiry (t = 30m00s), an IdP outage must fail loudly.
    clock.advance(Duration.ofSeconds(90));
    assertThatThrownBy(() -> tokenManager.getAccessToken())
        .isInstanceOf(OpenSkyTokenException.class)
        .hasMessageContaining("503")
        .hasMessageNotContaining(TEST_CLIENT_CREDENTIAL);

    assertThat(
            meterRegistry
                .get(OpenSkyTokenManager.METRIC_TOKEN_REFRESH)
                .tag("outcome", "failure")
                .counter()
                .count())
        .isEqualTo(2.0);

    // Once the IdP recovers, the manager seamlessly acquires a fresh token.
    mockServer.setNextTokenHttpStatus(200);
    String recoveredToken = tokenManager.getAccessToken();
    assertThat(recoveredToken).isNotEqualTo(initialToken);
    assertThat(
            meterRegistry
                .get(OpenSkyTokenManager.METRIC_TOKEN_REFRESH)
                .tag("outcome", "success")
                .counter()
                .count())
        .isEqualTo(2.0);
  }

  @Test
  void invalidateOnlyClearsMatchingTokenAndDoesNotClobberFresherToken() {
    String token1 = tokenManager.getAccessToken();
    tokenManager.invalidate(token1);

    String token2 = tokenManager.getAccessToken();
    assertThat(token2).isNotEqualTo(token1);
    assertThat(
            meterRegistry.get(OpenSkyTokenManager.METRIC_TOKEN_INVALIDATION).counter().count())
        .isEqualTo(1.0);

    // A stale thread attempting to invalidate token1 must NOT wipe out token2.
    tokenManager.invalidate(token1);
    assertThat(tokenManager.getAccessToken()).isEqualTo(token2);
    assertThat(
            meterRegistry.get(OpenSkyTokenManager.METRIC_TOKEN_INVALIDATION).counter().count())
        .isEqualTo(1.0);
    assertThat(mockServer.tokenEndpointHits()).isEqualTo(2);
  }

  @Test
  void shortTokenLifetimeClampsRefreshMarginAndSecretsAreRedactedEverywhere() {
    Instant issuedAt = Instant.parse("2026-12-29T10:00:00Z");
    OAuthAccessToken shortToken =
        OAuthAccessToken.fromExpiresIn("sensitive-bearer-value", 60L, issuedAt, REFRESH_MARGIN);

    // Margin (120s) exceeds half the 60s lifetime, so refreshAt is clamped to issuedAt + 30s.
    assertThat(shortToken.refreshAt()).isEqualTo(issuedAt.plusSeconds(30));
    assertThat(shortToken.expiresAt()).isEqualTo(issuedAt.plusSeconds(60));
    assertThat(shortToken.needsRefresh(issuedAt.plusSeconds(29))).isFalse();
    assertThat(shortToken.needsRefresh(issuedAt.plusSeconds(30))).isTrue();

    // Neither credentials nor bearer tokens may leak into toString() representations.
    assertThat(properties.toString())
        .contains("[REDACTED]")
        .doesNotContain(TEST_CLIENT_CREDENTIAL);
    assertThat(shortToken.toString())
        .contains("[REDACTED]")
        .doesNotContain("sensitive-bearer-value");

    OpenSkyTokenClient.OAuthTokenResponse response =
        new OpenSkyTokenClient.OAuthTokenResponse("sensitive-bearer-value", 1800L, "Bearer");
    assertThat(response.toString())
        .contains("[REDACTED]")
        .doesNotContain("sensitive-bearer-value");
  }

  @Test
  void missingCredentialsFailFastWithoutMakingAnyNetworkCall() {
    SimpleMeterRegistry isolatedRegistry = new SimpleMeterRegistry();
    OpenSkyOAuthProperties unconfigured =
        new OpenSkyOAuthProperties(
            mockServer.tokenUri(),
            "",
            "",
            REFRESH_MARGIN,
            Duration.ofSeconds(3),
            Duration.ofSeconds(5));
    RestClientOpenSkyTokenClient unconfiguredClient =
        new RestClientOpenSkyTokenClient(RestClient.create(), unconfigured);
    OpenSkyTokenManager unconfiguredManager =
        new OpenSkyTokenManager(unconfiguredClient, REFRESH_MARGIN, isolatedRegistry, clock);

    assertThatThrownBy(unconfiguredManager::getAccessToken)
        .isInstanceOf(OpenSkyTokenException.class)
        .hasMessageContaining("OPENSKY_CLIENT_ID");

    assertThat(mockServer.tokenEndpointHits()).isZero();
    assertThat(
            isolatedRegistry
                .get(OpenSkyTokenManager.METRIC_TOKEN_REFRESH)
                .tag("outcome", "failure")
                .counter()
                .count())
        .isEqualTo(1.0);
  }

  private Set<String> fetchConcurrentlyOnVirtualThreads(int threadCount) throws Exception {
    CountDownLatch ready = new CountDownLatch(threadCount);
    CountDownLatch go = new CountDownLatch(1);
    Set<String> tokens = ConcurrentHashMap.newKeySet();

    try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
      List<Future<Boolean>> futures = new ArrayList<>(threadCount);
      for (int i = 0; i < threadCount; i++) {
        futures.add(
            executor.submit(
                () -> {
                  assertThat(Thread.currentThread().isVirtual()).isTrue();
                  ready.countDown();
                  go.await(5, TimeUnit.SECONDS);
                  tokens.add(tokenManager.getAccessToken());
                  return true;
                }));
      }

      assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
      go.countDown();
      for (Future<Boolean> future : futures) {
        assertThat(future.get(10, TimeUnit.SECONDS)).isTrue();
      }
    }
    return tokens;
  }

  /** Deterministic mutable UTC clock for simulating multi-hour runs in milliseconds. */
  private static final class MutableClock extends Clock {
    private final AtomicReference<Instant> current;

    private MutableClock(Instant initialInstant) {
      this.current = new AtomicReference<>(initialInstant);
    }

    void advance(Duration delta) {
      current.updateAndGet(instant -> instant.plus(delta));
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return current.get();
    }
  }

  /**
   * Minimal loopback HTTP server emulating OpenSky's Keycloak OIDC token endpoint and a strict
   * bearer-protected API endpoint that enforces exact 30-minute token expiry.
   */
  private static final class MockOpenSkyServer {
    private static final String TOKEN_PATH =
        "/auth/realms/opensky-network/protocol/openid-connect/token";
    private static final String STATES_PATH = "/api/states/all";

    private final MutableClock clock;
    private final HttpServer server;
    private final AtomicInteger tokenHits = new AtomicInteger();
    private final AtomicInteger nextTokenStatus = new AtomicInteger(200);
    private final AtomicInteger tokenDelayMillis = new AtomicInteger(0);
    private final Map<String, Instant> validTokens = new ConcurrentHashMap<>();

    private MockOpenSkyServer(MutableClock clock) throws IOException {
      this.clock = clock;
      this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
      this.server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
      this.server.createContext(TOKEN_PATH, this::handleTokenRequest);
      this.server.createContext(STATES_PATH, this::handleProtectedStatesRequest);
    }

    void start() {
      server.start();
    }

    void stop() {
      server.stop(0);
    }

    URI tokenUri() {
      return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + TOKEN_PATH);
    }

    URI statesUri() {
      return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + STATES_PATH);
    }

    int tokenEndpointHits() {
      return tokenHits.get();
    }

    void setNextTokenHttpStatus(int status) {
      nextTokenStatus.set(status);
    }

    void setTokenResponseDelayMillis(int delayMillis) {
      tokenDelayMillis.set(delayMillis);
    }

    private void handleTokenRequest(HttpExchange exchange) throws IOException {
      try {
        int delay = tokenDelayMillis.get();
        if (delay > 0) {
          Thread.sleep(delay);
        }

        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
          writeResponse(exchange, 405, "{\"error\":\"method_not_allowed\"}");
          return;
        }

        String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
        if (contentType == null || !contentType.startsWith("application/x-www-form-urlencoded")) {
          writeResponse(exchange, 415, "{\"error\":\"unsupported_media_type\"}");
          return;
        }

        String body =
            new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        Map<String, String> form = parseFormUrlEncoded(body);
        if (!"client_credentials".equals(form.get("grant_type"))
            || !TEST_CLIENT_ID.equals(form.get("client_id"))
            || !TEST_CLIENT_CREDENTIAL.equals(form.get("client_secret"))) {
          writeResponse(exchange, 401, "{\"error\":\"invalid_client\"}");
          return;
        }

        int forcedStatus = nextTokenStatus.get();
        if (forcedStatus != 200) {
          writeResponse(exchange, forcedStatus, "{\"error\":\"temporarily_unavailable\"}");
          return;
        }

        int seq = tokenHits.incrementAndGet();
        String tokenValue = "opensky-jwt-" + seq;
        validTokens.put(tokenValue, clock.instant().plusSeconds(OPENSKY_TOKEN_TTL_SECONDS));

        String json =
            "{\"access_token\":\""
                + tokenValue
                + "\",\"expires_in\":"
                + OPENSKY_TOKEN_TTL_SECONDS
                + ",\"token_type\":\"Bearer\"}";
        writeResponse(exchange, 200, json);
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
        writeResponse(exchange, 500, "{\"error\":\"interrupted\"}");
      }
    }

    private void handleProtectedStatesRequest(HttpExchange exchange) throws IOException {
      String authHeader = exchange.getRequestHeaders().getFirst("Authorization");
      if (authHeader == null || !authHeader.startsWith("Bearer ")) {
        writeResponse(exchange, 401, "{\"error\":\"missing_bearer_token\"}");
        return;
      }

      String token = authHeader.substring("Bearer ".length());
      Instant expiresAt = validTokens.get(token);
      if (expiresAt == null || !clock.instant().isBefore(expiresAt)) {
        writeResponse(exchange, 401, "{\"error\":\"token_expired_or_invalid\"}");
        return;
      }

      writeResponse(exchange, 200, "{\"time\":1767000000,\"states\":[]}");
    }

    private static Map<String, String> parseFormUrlEncoded(String body) {
      Map<String, String> values = new HashMap<>();
      for (String pair : body.split("&")) {
        int idx = pair.indexOf('=');
        if (idx > 0) {
          String key = URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8);
          String value = URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8);
          values.put(key, value);
        }
      }
      return values;
    }

    private static void writeResponse(HttpExchange exchange, int status, String json)
        throws IOException {
      byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().set("Content-Type", "application/json");
      exchange.sendResponseHeaders(status, bytes.length);
      try (OutputStream out = exchange.getResponseBody()) {
        out.write(bytes);
      }
    }
  }
}
