package dk.helitrack.adapter.in.opensky;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dk.helitrack.adapter.in.web.FeedStatusController;
import dk.helitrack.domain.model.RejectionCounter;
import dk.helitrack.domain.model.SurveillanceSource;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.health.contributor.Health;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Verifies Sub-Task 1.3.5 (Feed health) and requirement HT-ING-02: HTTP timeouts, Spring Framework
 * 7.1 built-in {@code RetryTemplate} with jitter, marking the feed {@code STALE} within 90 s when
 * connection is cut (3 consecutive failed polls), keeping the service alive, exposing operator
 * status, and recovering automatically when connectivity returns.
 */
class OpenSkyFeedHealthTest {

  @TempDir Path tempDir;

  @Test
  void cuttingConnectionMarksFeedStaleWithin90SecondsAndRecoversAutomatically() throws Exception {
    MutableClock clock = new MutableClock(Instant.parse("2026-12-29T08:00:00Z"));
    SimpleMeterRegistry registry = new SimpleMeterRegistry();

    HttpServer server = startMockOpenSkyServer(0, clock, 0);
    int port = server.getAddress().getPort();

    OpenSkyFeedHealthMonitor monitor =
        new OpenSkyFeedHealthMonitor(
            "opensky-live", 3, Duration.ofSeconds(90), registry, clock);
    OpenSkyFeedHealthIndicator healthIndicator = new OpenSkyFeedHealthIndicator(monitor);
    FeedStatusController controller = new FeedStatusController(monitor);

    OpenSkyResilienceProperties fastTestRetry =
        new OpenSkyResilienceProperties(
            2L,
            Duration.ofMillis(15),
            Duration.ofMillis(10),
            2.0,
            Duration.ofMillis(100),
            Duration.ofSeconds(2),
            3,
            Duration.ofSeconds(90));

    OpenSkyStateClient rawClient = buildHttpStateClient(port, Duration.ofSeconds(1), Duration.ofSeconds(1), registry, clock);
    OpenSkyStateClient retryingClient =
        new RetryingOpenSkyStateClient(rawClient, fastTestRetry, registry);

    OpenSkySchedulerProperties schedulerProps =
        new OpenSkySchedulerProperties(
            false,
            4_000,
            0.90,
            0.30,
            Duration.ofSeconds(30),
            2,
            Duration.ofMinutes(5),
            tempDir.resolve("feed-health-cut.properties"));

    OpenSkyCreditBudgetScheduler scheduler =
        new OpenSkyCreditBudgetScheduler(
            retryingClient,
            GeoBoundingBox.DENMARK,
            schedulerProps,
            new AtomicFileCreditBudgetStore(schedulerProps.stateFile()),
            monitor,
            registry,
            clock);

    try {
      // 1. Poll at t = 00:00 succeeds -> feed is HEALTHY.
      assertThat(scheduler.pollIfDue().status()).isEqualTo(ScheduledPollOutcome.Status.EXECUTED);
      assertThat(monitor.snapshot().state()).isEqualTo(FeedHealthState.HEALTHY);
      assertThat(healthIndicator.health().getStatus().getCode()).isEqualTo("UP");
      assertThat(registry.get(OpenSkyFeedHealthMonitor.METRIC_FEED_STALE).gauge().value())
          .isEqualTo(0.0);

      // 2. Cut the connection completely (stop listening on TCP port).
      server.stop(0);
      server = null;

      // Poll #1 after cut at t = 00:30 (30 s) -> fails after retries -> DEGRADED (1/3).
      clock.advance(Duration.ofSeconds(30));
      assertThat(scheduler.pollIfDue().status()).isEqualTo(ScheduledPollOutcome.Status.FAILED);
      assertThat(monitor.snapshot().state()).isEqualTo(FeedHealthState.DEGRADED);
      assertThat(monitor.snapshot().consecutiveFailures()).isEqualTo(1);
      assertThat(healthIndicator.health().getStatus().getCode()).isEqualTo("DEGRADED");

      // Poll #2 after cut at t = 01:00 (60 s) -> fails after retries -> DEGRADED (2/3).
      clock.advance(Duration.ofSeconds(30));
      assertThat(scheduler.pollIfDue().status()).isEqualTo(ScheduledPollOutcome.Status.FAILED);
      assertThat(monitor.snapshot().state()).isEqualTo(FeedHealthState.DEGRADED);
      assertThat(monitor.snapshot().consecutiveFailures()).isEqualTo(2);

      // Poll #3 after cut at t = 01:30 (90 s, 3 polls in a row failed) -> STALE (HT-ING-02)!
      clock.advance(Duration.ofSeconds(30));
      assertThat(scheduler.pollIfDue().status()).isEqualTo(ScheduledPollOutcome.Status.FAILED);

      FeedHealthSnapshot staleSnap = monitor.snapshot();
      assertThat(staleSnap.state()).isEqualTo(FeedHealthState.STALE);
      assertThat(staleSnap.isStale()).isTrue();
      assertThat(staleSnap.consecutiveFailures()).isEqualTo(3);
      assertThat(staleSnap.secondsSinceLastSuccess()).isEqualTo(90L);
      assertThat(staleSnap.lastError()).isNotBlank();

      // Operator visibility via Actuator HealthIndicator, Micrometer gauge, and REST controller.
      Health actuatorHealth = healthIndicator.health();
      assertThat(actuatorHealth.getStatus().getCode()).isEqualTo("STALE");
      assertThat(actuatorHealth.getDetails()).containsEntry("consecutiveFailures", 3);
      assertThat(registry.get(OpenSkyFeedHealthMonitor.METRIC_FEED_STALE).gauge().value())
          .isEqualTo(1.0);
      assertThat(controller.feedStatuses())
          .hasSize(1)
          .first()
          .satisfies(s -> assertThat(s.state()).isEqualTo(FeedHealthState.STALE));

      // Verify Spring 7.1 RetryTemplate actually executed retries (2 retries per failed poll = 6).
      assertThat(
              registry
                  .get(RetryingOpenSkyStateClient.METRIC_RETRY_ATTEMPTS)
                  .tag("outcome", "retry")
                  .counter()
                  .count())
          .isEqualTo(6.0);
      assertThat(
              registry
                  .get(RetryingOpenSkyStateClient.METRIC_RETRY_ATTEMPTS)
                  .tag("outcome", "exhausted")
                  .counter()
                  .count())
          .isEqualTo(3.0);

      // 3. Restore connectivity on the same port without restarting the service.
      server = startMockOpenSkyServer(port, clock, 0);
      clock.advance(Duration.ofSeconds(30));
      assertThat(scheduler.pollIfDue().status()).isEqualTo(ScheduledPollOutcome.Status.EXECUTED);

      FeedHealthSnapshot recovered = monitor.snapshot();
      assertThat(recovered.state()).isEqualTo(FeedHealthState.HEALTHY);
      assertThat(recovered.consecutiveFailures()).isZero();
      assertThat(recovered.lastError()).isNull();
      assertThat(healthIndicator.health().getStatus().getCode()).isEqualTo("UP");
      assertThat(registry.get(OpenSkyFeedHealthMonitor.METRIC_FEED_STALE).gauge().value())
          .isEqualTo(0.0);
    } finally {
      if (server != null) {
        server.stop(0);
      }
    }
  }

  @Test
  void springRetryWithJitterRecoversTransient503WithinOnePollAndNeverRetries429() {
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    OpenSkyResilienceProperties props =
        new OpenSkyResilienceProperties(
            2L,
            Duration.ofMillis(15),
            Duration.ofMillis(10),
            2.0,
            Duration.ofMillis(100),
            Duration.ofSeconds(2),
            3,
            Duration.ofSeconds(90));

    AtomicInteger attempts = new AtomicInteger();
    OpenSkyStateClient flakyDelegate =
        new OpenSkyStateClient() {
          @Override
          public OpenSkyPollResult fetchStates() {
            return fetchStates(GeoBoundingBox.DENMARK);
          }

          @Override
          public OpenSkyPollResult fetchStates(GeoBoundingBox boundingBox) {
            int attempt = attempts.incrementAndGet();
            if (attempt <= 2) {
              throw new OpenSkyApiException("Transient upstream 503", 503, null);
            }
            Instant now = Instant.parse("2026-12-29T08:00:00Z");
            return new OpenSkyPollResult(now, now, List.of(), Map.of(), OptionalInt.of(3999));
          }
        };

    RetryingOpenSkyStateClient retryingClient =
        new RetryingOpenSkyStateClient(flakyDelegate, props, registry);

    // Fails twice with 503, succeeds on 3rd attempt (initial + 2 retries) -> single poll succeeds!
    OpenSkyPollResult result = retryingClient.fetchStates();
    assertThat(result.rateLimitRemaining()).hasValue(3999);
    assertThat(attempts.get()).isEqualTo(3);
    assertThat(
            registry
                .get(RetryingOpenSkyStateClient.METRIC_RETRY_ATTEMPTS)
                .tag("outcome", "retry")
                .counter()
                .count())
        .isEqualTo(2.0);
    assertThat(
            registry
                .get(RetryingOpenSkyStateClient.METRIC_RETRY_ATTEMPTS)
                .tag("outcome", "exhausted")
                .counter()
                .count())
        .isZero();

    // HTTP 429 MUST NOT be retried by RetryTemplate (goes directly to credit scheduler).
    AtomicInteger rateLimitAttempts = new AtomicInteger();
    OpenSkyStateClient rateLimitedDelegate =
        new OpenSkyStateClient() {
          @Override
          public OpenSkyPollResult fetchStates() {
            return fetchStates(GeoBoundingBox.DENMARK);
          }

          @Override
          public OpenSkyPollResult fetchStates(GeoBoundingBox boundingBox) {
            rateLimitAttempts.incrementAndGet();
            throw new OpenSkyRateLimitException("429 Too Many Requests", Duration.ofSeconds(120), null);
          }
        };

    RetryingOpenSkyStateClient nonRetrying429Client =
        new RetryingOpenSkyStateClient(rateLimitedDelegate, props, new SimpleMeterRegistry());
    assertThatThrownBy(nonRetrying429Client::fetchStates)
        .isInstanceOf(OpenSkyRateLimitException.class);
    assertThat(rateLimitAttempts.get()).isEqualTo(1);
  }

  @Test
  void readTimeoutFailsFastWithoutHangingAndMarksStaleAfterThreeConsecutiveTimeouts()
      throws Exception {
    MutableClock clock = new MutableClock(Instant.parse("2026-12-29T09:00:00Z"));
    SimpleMeterRegistry registry = new SimpleMeterRegistry();

    // Server stalls for 1200ms while client read timeout is 150ms.
    HttpServer slowServer = startMockOpenSkyServer(0, clock, 1_200);
    try {
      int port = slowServer.getAddress().getPort();
      OpenSkyFeedHealthMonitor monitor =
          new OpenSkyFeedHealthMonitor("opensky-live", 3, Duration.ofSeconds(90), registry, clock);

      OpenSkyResilienceProperties retryProps =
          new OpenSkyResilienceProperties(
              1L,
              Duration.ofMillis(10),
              Duration.ofMillis(5),
              1.5,
              Duration.ofMillis(50),
              Duration.ofSeconds(1),
              3,
              Duration.ofSeconds(90));

      OpenSkyStateClient rawClient =
          buildHttpStateClient(port, Duration.ofMillis(200), Duration.ofMillis(150), registry, clock);
      OpenSkyStateClient retryingClient =
          new RetryingOpenSkyStateClient(rawClient, retryProps, registry);

      OpenSkySchedulerProperties schedulerProps =
          new OpenSkySchedulerProperties(
              false,
              4_000,
              0.90,
              0.30,
              Duration.ofSeconds(30),
              2,
              Duration.ofMinutes(5),
              tempDir.resolve("timeout-budget.properties"));

      OpenSkyCreditBudgetScheduler scheduler =
          new OpenSkyCreditBudgetScheduler(
              retryingClient,
              GeoBoundingBox.DENMARK,
              schedulerProps,
              new AtomicFileCreditBudgetStore(schedulerProps.stateFile()),
              monitor,
              registry,
              clock);

      for (int i = 0; i < 3; i++) {
        assertThat(scheduler.pollIfDue().status()).isEqualTo(ScheduledPollOutcome.Status.FAILED);
        clock.advance(Duration.ofSeconds(30));
      }

      assertThat(monitor.snapshot().state()).isEqualTo(FeedHealthState.STALE);
      assertThat(monitor.snapshot().consecutiveFailures()).isEqualTo(3);
    } finally {
      slowServer.stop(0);
    }
  }

  @Test
  void timeBasedStalenessMarksFeedStaleAt90SecondsWithoutSuccess() {
    MutableClock clock = new MutableClock(Instant.parse("2026-12-29T10:00:00Z"));
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    OpenSkyFeedHealthMonitor monitor =
        new OpenSkyFeedHealthMonitor("opensky-live", 3, Duration.ofSeconds(90), registry, clock);

    assertThat(monitor.snapshot().state()).isEqualTo(FeedHealthState.IDLE);

    monitor.recordSuccess(clock.instant());
    assertThat(monitor.snapshot().state()).isEqualTo(FeedHealthState.HEALTHY);

    clock.advance(Duration.ofSeconds(89));
    assertThat(monitor.snapshot().state()).isEqualTo(FeedHealthState.HEALTHY);

    clock.advance(Duration.ofSeconds(1)); // Exactly 90s elapsed since last success.
    assertThat(monitor.snapshot().state()).isEqualTo(FeedHealthState.STALE);
    assertThat(registry.get(OpenSkyFeedHealthMonitor.METRIC_FEED_STALE).gauge().value())
        .isEqualTo(1.0);
  }

  private static OpenSkyStateClient buildHttpStateClient(
      int port,
      Duration connectTimeout,
      Duration readTimeout,
      SimpleMeterRegistry registry,
      Clock clock) {
    URI baseUrl = URI.create("http://127.0.0.1:" + port + "/api");
    OpenSkyApiProperties apiProps =
        new OpenSkyApiProperties(
            baseUrl,
            "opensky-live",
            true,
            GeoBoundingBox.DENMARK.minLatitude(),
            GeoBoundingBox.DENMARK.maxLatitude(),
            GeoBoundingBox.DENMARK.minLongitude(),
            GeoBoundingBox.DENMARK.maxLongitude(),
            connectTimeout,
            readTimeout);

    HttpClient httpClient = HttpClient.newBuilder().connectTimeout(connectTimeout).build();
    JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
    requestFactory.setReadTimeout(readTimeout);

    RestClient restClient = RestClient.builder().requestFactory(requestFactory).build();
    OpenSkyStateVectorMapper mapper =
        new OpenSkyStateVectorMapper(
            SurveillanceSource.live("opensky-live"), new RejectionCounter(), registry);
    OpenSkyTokenProvider stubTokens =
        new OpenSkyTokenProvider() {
          @Override
          public String getAccessToken() {
            return "test-bearer-token";
          }

          @Override
          public void invalidate(String rejectedToken) {}
        };
    return new RestClientOpenSkyStateClient(restClient, stubTokens, mapper, apiProps, clock);
  }

  private static HttpServer startMockOpenSkyServer(int port, MutableClock clock, long delayMillis)
      throws IOException {
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
    server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
    server.createContext(
        "/api/states/all",
        (HttpExchange exchange) -> {
          if (delayMillis > 0) {
            try {
              Thread.sleep(delayMillis);
            } catch (InterruptedException ex) {
              Thread.currentThread().interrupt();
              return;
            }
          }
          String body = "{\"time\":" + clock.instant().getEpochSecond() + ",\"states\":[]}";
          byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
          exchange
              .getResponseHeaders()
              .set(RestClientOpenSkyStateClient.HEADER_RATE_LIMIT_REMAINING, "3995");
          exchange.getResponseHeaders().set("Content-Type", "application/json");
          try {
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
              out.write(bytes);
            }
          } catch (IOException ignored) {
            // Expected when client disconnects on read timeout.
          }
        });
    server.start();
    return server;
  }

  private static final class MutableClock extends Clock {
    private final AtomicReference<Instant> current;

    private MutableClock(Instant initial) {
      this.current = new AtomicReference<>(initial);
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
}
