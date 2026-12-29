package dk.helitrack.adapter.in.opensky;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dk.helitrack.domain.model.RejectionCounter;
import dk.helitrack.domain.model.SurveillanceSource;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.client.RestClient;

/**
 * Verifies Sub-Task 1.3.3 (Credit budget scheduler) and requirement HT-ING-01: obeying {@code
 * X-Rate-Limit-Retry-After-Seconds} after HTTP 429, reading {@code X-Rate-Limit-Remaining},
 * proactive slowdown before quota exhaustion, and staying strictly below 90% of daily quota across
 * a full simulated UTC day including process restarts.
 */
class OpenSkyCreditBudgetSchedulerTest {

  @TempDir Path tempDir;

  @Test
  void simulated429OverHttpPausesPollingForExactRetryAfterDuration() throws Exception {
    MutableClock clock = new MutableClock(Instant.parse("2026-12-29T08:00:00Z"));
    AtomicInteger httpCalls = new AtomicInteger();
    AtomicInteger nextStatus = new AtomicInteger(429);

    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/api/states/all",
        (HttpExchange exchange) -> {
          httpCalls.incrementAndGet();
          int status = nextStatus.get();
          String body;
          if (status == 429) {
            exchange
                .getResponseHeaders()
                .set(RestClientOpenSkyStateClient.HEADER_RATE_LIMIT_RETRY_AFTER, "180");
            body = "{\"message\":\"Too Many Requests\"}";
          } else {
            exchange
                .getResponseHeaders()
                .set(RestClientOpenSkyStateClient.HEADER_RATE_LIMIT_REMAINING, "3999");
            body = "{\"time\":" + clock.instant().getEpochSecond() + ",\"states\":[]}";
          }
          byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().set("Content-Type", "application/json");
          exchange.sendResponseHeaders(status, bytes.length);
          try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
          }
        });
    server.start();

    try {
      SimpleMeterRegistry registry = new SimpleMeterRegistry();
      URI baseUrl = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/api");
      OpenSkyApiProperties apiProps =
          new OpenSkyApiProperties(
              baseUrl,
              "opensky-live",
              true,
              GeoBoundingBox.DENMARK.minLatitude(),
              GeoBoundingBox.DENMARK.maxLatitude(),
              GeoBoundingBox.DENMARK.minLongitude(),
              GeoBoundingBox.DENMARK.maxLongitude(),
              Duration.ofSeconds(3),
              Duration.ofSeconds(5));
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
      RestClientOpenSkyStateClient httpClient =
          new RestClientOpenSkyStateClient(
              RestClient.create(), stubTokens, mapper, apiProps, clock);

      OpenSkySchedulerProperties schedulerProps = defaultProperties("http-429.properties");
      OpenSkyCreditBudgetScheduler scheduler =
          new OpenSkyCreditBudgetScheduler(
              httpClient,
              GeoBoundingBox.DENMARK,
              schedulerProps,
              new AtomicFileCreditBudgetStore(schedulerProps.stateFile()),
              registry,
              clock);

      // 1. First poll receives HTTP 429 with X-Rate-Limit-Retry-After-Seconds: 180.
      ScheduledPollOutcome first = scheduler.pollIfDue();
      assertThat(first.status()).isEqualTo(ScheduledPollOutcome.Status.RATE_LIMITED);
      assertThat(first.nextEligiblePollAt()).isEqualTo(Instant.parse("2026-12-29T08:03:00Z"));
      assertThat(httpCalls.get()).isEqualTo(1);

      // 2. Subsequent ticks during the 180-second window make ZERO HTTP requests.
      nextStatus.set(200);
      clock.advance(Duration.ofSeconds(30));
      assertThat(scheduler.pollIfDue().status())
          .isEqualTo(ScheduledPollOutcome.Status.PAUSED_RATE_LIMIT);
      clock.advance(Duration.ofSeconds(149)); // 08:02:59Z -> still 1 second remaining!
      assertThat(scheduler.pollIfDue().status())
          .isEqualTo(ScheduledPollOutcome.Status.PAUSED_RATE_LIMIT);
      assertThat(httpCalls.get()).isEqualTo(1);

      // 3. Exactly at 08:03:00Z (180s elapsed), polling resumes cleanly.
      clock.advance(Duration.ofSeconds(1));
      ScheduledPollOutcome resumed = scheduler.pollIfDue();
      assertThat(resumed.status()).isEqualTo(ScheduledPollOutcome.Status.EXECUTED);
      assertThat(httpCalls.get()).isEqualTo(2);
      assertThat(resumed.budget().remainingCredits()).isEqualTo(3_999);
    } finally {
      server.stop(0);
    }
  }

  @Test
  void simulated24HourDanishDayEndsBelow90PercentQuotaAndSlowsDownProactively() {
    MutableClock clock = new MutableClock(Instant.parse("2026-12-29T00:00:00Z"));
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    SimulatedOpenSkyFeed feed = new SimulatedOpenSkyFeed(clock, 4_000);
    OpenSkySchedulerProperties props = defaultProperties("danish-24h.properties");

    OpenSkyCreditBudgetScheduler scheduler =
        new OpenSkyCreditBudgetScheduler(
            feed,
            GeoBoundingBox.DENMARK,
            props,
            new AtomicFileCreditBudgetStore(props.stateFile()),
            registry,
            clock);

    Duration maxObservedInterval = Duration.ZERO;
    int executedPolls = 0;

    // Step across an entire 24-hour UTC day in 10-second scheduler ticks (8,640 ticks).
    for (int tick = 0; tick < 8_640; tick++) {
      ScheduledPollOutcome outcome = scheduler.pollIfDue();
      if (outcome.status() == ScheduledPollOutcome.Status.EXECUTED) {
        executedPolls++;
        if (outcome.budget().currentInterval().compareTo(maxObservedInterval) > 0) {
          maxObservedInterval = outcome.budget().currentInterval();
        }
      }
      clock.advance(Duration.ofSeconds(10));
    }

    CreditBudgetSnapshot endOfDay = scheduler.snapshot();
    // 2,800 polls at 30s + proactive slowdown to 60s below 30% remaining -> ~2,840 credits (71%).
    assertThat(executedPolls).isEqualTo(feed.totalCreditsCharged());
    assertThat(endOfDay.quotaUsedFraction()).isLessThan(0.90);
    assertThat(endOfDay.spentCreditsToday()).isLessThan(3_600);
    assertThat(maxObservedInterval).isGreaterThanOrEqualTo(Duration.ofSeconds(60));
    assertThat(registry.get(OpenSkyCreditBudgetScheduler.METRIC_BUDGET_REMAINING).gauge().value())
        .isEqualTo((double) endOfDay.remainingCredits());
    assertThat(registry.get(OpenSkyCreditBudgetScheduler.METRIC_BUDGET_SPENT_TODAY).gauge().value())
        .isEqualTo((double) endOfDay.spentCreditsToday());
  }

  @Test
  void aggressivePollingAndExternalQuotaDropStayStrictlyBelow90PercentQuota() {
    MutableClock clock = new MutableClock(Instant.parse("2026-12-29T00:00:00Z"));
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    SimulatedOpenSkyFeed feed = new SimulatedOpenSkyFeed(clock, 4_000);

    // 2-credit North Sea box + aggressive 10s base interval would naively burn 17,280 credits/day!
    GeoBoundingBox wideNorthSeaBox = new GeoBoundingBox(54.0, 58.5, 4.0, 15.5);
    assertThat(wideNorthSeaBox.estimatedOpenSkyCredits()).isEqualTo(2);

    OpenSkySchedulerProperties aggressiveProps =
        new OpenSkySchedulerProperties(
            false,
            4_000,
            0.90,
            0.30,
            Duration.ofSeconds(10),
            2,
            Duration.ofMinutes(5),
            tempDir.resolve("aggressive-day.properties"));

    OpenSkyCreditBudgetScheduler scheduler =
        new OpenSkyCreditBudgetScheduler(
            feed,
            wideNorthSeaBox,
            aggressiveProps,
            new AtomicFileCreditBudgetStore(aggressiveProps.stateFile()),
            registry,
            clock);

    boolean externalUsageInjected = false;
    for (int tick = 0; tick < 8_640; tick++) {
      // Mid-day surprise: another client on the same OpenSky account consumes 500 credits.
      if (!externalUsageInjected && tick == 4_320) {
        feed.consumeExternalCredits(500);
        externalUsageInjected = true;
      }
      scheduler.pollIfDue();
      clock.advance(Duration.ofSeconds(10));
    }

    CreditBudgetSnapshot endOfDay = scheduler.snapshot();
    // Even with aggressive cadence, 2-credit box, and 500 external credits spent -> strictly < 90%!
    assertThat(feed.totalCreditsCharged()).isLessThan(3_600);
    assertThat(endOfDay.quotaUsedFraction()).isLessThan(0.90);
    assertThat(endOfDay.currentInterval()).isGreaterThan(Duration.ofSeconds(10));
  }

  @Test
  void repeatedProcessRestartsAcross24HoursPreserveQuotaAnd429Pauses() {
    MutableClock clock = new MutableClock(Instant.parse("2026-12-29T00:00:00Z"));
    SimulatedOpenSkyFeed feed = new SimulatedOpenSkyFeed(clock, 4_000);
    Path sharedStateFile = tempDir.resolve("restart-safe-budget.properties");

    OpenSkySchedulerProperties props =
        new OpenSkySchedulerProperties(
            false,
            4_000,
            0.90,
            0.30,
            Duration.ofSeconds(20), // Aggressive 20s cadence -> 4,320/day without throttling!
            2,
            Duration.ofMinutes(5),
            sharedStateFile);

    AtomicFileCreditBudgetStore store = new AtomicFileCreditBudgetStore(sharedStateFile);
    OpenSkyCreditBudgetScheduler scheduler =
        new OpenSkyCreditBudgetScheduler(
            feed, GeoBoundingBox.DENMARK, props, store, new SimpleMeterRegistry(), clock);

    int restarts = 0;
    // Simulate a 24-hour day with 10 process restarts AND a 429 pause spanning across a restart!
    for (int tick = 0; tick < 8_640; tick++) {
      if (tick == 1_000) {
        // Advance to the exact next due poll instant so the injected 429 fires on a live poll.
        Instant nextDue = scheduler.snapshot().nextEligiblePollAt();
        if (nextDue != null && clock.instant().isBefore(nextDue)) {
          clock.set(nextDue);
        }
        // Inject a 300-second HTTP 429 right before a simulated crash/restart!
        feed.triggerNext429(Duration.ofSeconds(300));
        ScheduledPollOutcome rateLimited = scheduler.pollIfDue();
        assertThat(rateLimited.status()).isEqualTo(ScheduledPollOutcome.Status.RATE_LIMITED);
        int callsBeforeRestart = feed.httpCalls();

        // Crash and recreate a brand-new scheduler instance reading the same atomic state file.
        scheduler =
            new OpenSkyCreditBudgetScheduler(
                feed, GeoBoundingBox.DENMARK, props, store, new SimpleMeterRegistry(), clock);
        restarts++;

        // Advance 60 seconds (still inside the 300s pause): restarted instance MUST stay paused!
        clock.advance(Duration.ofSeconds(60));
        tick += 6;
        assertThat(scheduler.pollIfDue().status())
            .isEqualTo(ScheduledPollOutcome.Status.PAUSED_RATE_LIMIT);
        assertThat(feed.httpCalls()).isEqualTo(callsBeforeRestart);
        continue;
      }

      if (tick > 0 && tick % 900 == 0) {
        // Periodic process restart every 2.5 hours.
        scheduler =
            new OpenSkyCreditBudgetScheduler(
                feed, GeoBoundingBox.DENMARK, props, store, new SimpleMeterRegistry(), clock);
        restarts++;
      }

      scheduler.pollIfDue();
      clock.advance(Duration.ofSeconds(10));
    }

    assertThat(restarts).isGreaterThanOrEqualTo(9);
    assertThat(feed.totalCreditsCharged()).isLessThan(3_600);
    assertThat(scheduler.snapshot().quotaUsedFraction()).isLessThan(0.90);
  }

  @Test
  void utcMidnightRolloverResetsDailyQuotaWhilePreservingActive429PauseAcrossMidnight() {
    MutableClock clock = new MutableClock(Instant.parse("2026-12-29T23:55:00Z"));
    SimulatedOpenSkyFeed feed = new SimulatedOpenSkyFeed(clock, 4_000);
    // Start with only 400 credits remaining (exact 90% ceiling already reached).
    feed.consumeExternalCredits(3_599);

    OpenSkySchedulerProperties props = defaultProperties("midnight-rollover.properties");
    OpenSkyCreditBudgetScheduler scheduler =
        new OpenSkyCreditBudgetScheduler(
            feed,
            GeoBoundingBox.DENMARK,
            props,
            new AtomicFileCreditBudgetStore(props.stateFile()),
            new SimpleMeterRegistry(),
            clock);

    // First poll consumes the final usable credit (3599 -> 3600 remaining=400); second hits cap.
    assertThat(scheduler.pollIfDue().status()).isEqualTo(ScheduledPollOutcome.Status.EXECUTED);
    clock.advance(Duration.ofSeconds(60));
    assertThat(scheduler.pollIfDue().status())
        .isEqualTo(ScheduledPollOutcome.Status.PAUSED_QUOTA_CAP);

    // Advance past UTC midnight (2026-12-30T00:00:00Z): daily budget resets cleanly.
    clock.advance(Duration.ofMinutes(4));
    feed.resetProviderDailyQuota(4_000);
    ScheduledPollOutcome nextDay = scheduler.pollIfDue();
    assertThat(nextDay.status()).isEqualTo(ScheduledPollOutcome.Status.EXECUTED);
    assertThat(nextDay.budget().spentCreditsToday()).isEqualTo(1);
    assertThat(nextDay.budget().remainingCredits()).isEqualTo(3_999);

    // Now test a 429 received at 23:55:00Z with 600s Retry-After straddling midnight.
    clock.set(Instant.parse("2026-12-30T23:55:00Z"));
    feed.triggerNext429(Duration.ofSeconds(600));
    assertThat(scheduler.pollIfDue().status()).isEqualTo(ScheduledPollOutcome.Status.RATE_LIMITED);

    // At 2026-12-31T00:02:00Z (new UTC day, but 3 minutes left in 429 pause), MUST stay paused.
    clock.set(Instant.parse("2026-12-31T00:02:00Z"));
    feed.resetProviderDailyQuota(4_000);
    assertThat(scheduler.pollIfDue().status())
        .isEqualTo(ScheduledPollOutcome.Status.PAUSED_RATE_LIMIT);

    // At 2026-12-31T00:05:00Z, pause ends and polling resumes on the fresh day's budget.
    clock.set(Instant.parse("2026-12-31T00:05:00Z"));
    assertThat(scheduler.pollIfDue().status()).isEqualTo(ScheduledPollOutcome.Status.EXECUTED);
  }

  private OpenSkySchedulerProperties defaultProperties(String fileName) {
    return new OpenSkySchedulerProperties(
        false,
        4_000,
        0.90,
        0.30,
        Duration.ofSeconds(30),
        2,
        Duration.ofMinutes(5),
        tempDir.resolve(fileName));
  }

  /** Deterministic mutable UTC clock for simulating 24-hour runs in milliseconds. */
  private static final class MutableClock extends Clock {
    private final AtomicReference<Instant> current;

    private MutableClock(Instant initial) {
      this.current = new AtomicReference<>(initial);
    }

    void advance(Duration delta) {
      current.updateAndGet(instant -> instant.plus(delta));
    }

    void set(Instant instant) {
      current.set(instant);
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

  /** In-memory OpenSky state client stub tracking exact provider-side credits and 429 triggers. */
  private static final class SimulatedOpenSkyFeed implements OpenSkyStateClient {
    private final MutableClock clock;
    private int providerRemaining;
    private int totalCreditsCharged;
    private int httpCalls;
    private Duration next429RetryAfter;

    private SimulatedOpenSkyFeed(MutableClock clock, int dailyQuota) {
      this.clock = clock;
      this.providerRemaining = dailyQuota;
    }

    void consumeExternalCredits(int credits) {
      providerRemaining = Math.max(0, providerRemaining - credits);
      totalCreditsCharged += credits;
    }

    void resetProviderDailyQuota(int dailyQuota) {
      providerRemaining = dailyQuota;
    }

    void triggerNext429(Duration retryAfter) {
      this.next429RetryAfter = retryAfter;
    }

    int totalCreditsCharged() {
      return totalCreditsCharged;
    }

    int httpCalls() {
      return httpCalls;
    }

    @Override
    public OpenSkyPollResult fetchStates() {
      return fetchStates(GeoBoundingBox.DENMARK);
    }

    @Override
    public OpenSkyPollResult fetchStates(GeoBoundingBox boundingBox) {
      httpCalls++;
      if (next429RetryAfter != null) {
        Duration delay = next429RetryAfter;
        next429RetryAfter = null;
        throw new OpenSkyRateLimitException("Simulated HTTP 429", delay, null);
      }
      int cost = boundingBox.estimatedOpenSkyCredits();
      providerRemaining = Math.max(0, providerRemaining - cost);
      totalCreditsCharged += cost;
      Instant now = clock.instant();
      return new OpenSkyPollResult(
          now, now, java.util.List.of(), Map.of(), OptionalInt.of(providerRemaining));
    }
  }
}
