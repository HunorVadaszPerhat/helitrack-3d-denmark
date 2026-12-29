package dk.helitrack.adapter.in.opensky;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Credit-budgeted OpenSky polling scheduler (Sub-Task 1.3.3, HT-ING-01).
 *
 * <p>Reads OpenSky's {@code X-Rate-Limit-Remaining} header on every response, obeys {@code
 * X-Rate-Limit-Retry-After-Seconds} after HTTP 429, proactively slows down when approaching the
 * daily quota ceiling, and persists budget + pause state across restarts so the service stays
 * strictly below 90% of the provider's daily quota under all polling conditions.
 */
public class OpenSkyCreditBudgetScheduler {

  public static final String METRIC_BUDGET_REMAINING = "helitrack.opensky.budget.remaining";
  public static final String METRIC_BUDGET_SPENT_TODAY = "helitrack.opensky.budget.spent.today";
  public static final String METRIC_BUDGET_INTERVAL_SECONDS =
      "helitrack.opensky.budget.current_interval.seconds";
  public static final String METRIC_PAUSE_REMAINING_SECONDS =
      "helitrack.opensky.scheduler.pause.remaining.seconds";
  public static final String METRIC_SCHEDULER_POLLS = "helitrack.opensky.scheduler.polls";

  private static final Logger log = LoggerFactory.getLogger(OpenSkyCreditBudgetScheduler.class);

  private final OpenSkyStateClient stateClient;
  private final GeoBoundingBox boundingBox;
  private final OpenSkySchedulerProperties properties;
  private final OpenSkyCreditBudgetStore budgetStore;
  private final OpenSkyFeedHealthMonitor feedHealthMonitor;
  private final Clock clock;
  private final int costPerPoll;
  private final int maxUsableCredits;
  private final int safetyReserveCredits;
  private final int throttleRemainingThreshold;

  private final ReentrantLock lock = new ReentrantLock();
  private final Map<ScheduledPollOutcome.Status, Counter> outcomeCounters;

  private volatile CreditBudgetSnapshot state;

  public OpenSkyCreditBudgetScheduler(
      OpenSkyStateClient stateClient,
      GeoBoundingBox boundingBox,
      OpenSkySchedulerProperties properties,
      OpenSkyCreditBudgetStore budgetStore,
      MeterRegistry meterRegistry,
      Clock clock) {
    this(stateClient, boundingBox, properties, budgetStore, null, meterRegistry, clock);
  }

  public OpenSkyCreditBudgetScheduler(
      OpenSkyStateClient stateClient,
      GeoBoundingBox boundingBox,
      OpenSkySchedulerProperties properties,
      OpenSkyCreditBudgetStore budgetStore,
      OpenSkyFeedHealthMonitor feedHealthMonitor,
      MeterRegistry meterRegistry,
      Clock clock) {
    this.stateClient = Objects.requireNonNull(stateClient, "stateClient must not be null");
    this.boundingBox = Objects.requireNonNull(boundingBox, "boundingBox must not be null");
    this.properties = Objects.requireNonNull(properties, "properties must not be null");
    this.budgetStore = Objects.requireNonNull(budgetStore, "budgetStore must not be null");
    this.feedHealthMonitor = feedHealthMonitor;
    Objects.requireNonNull(meterRegistry, "meterRegistry must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");

    this.costPerPoll = boundingBox.estimatedOpenSkyCredits();
    this.maxUsableCredits = properties.maxUsableCreditsPerDay();
    this.safetyReserveCredits = properties.dailyQuota() - this.maxUsableCredits;
    this.throttleRemainingThreshold = properties.throttleRemainingCreditsThreshold();

    this.state = loadOrInitializeState(clock.instant());

    EnumMap<ScheduledPollOutcome.Status, Counter> counters =
        new EnumMap<>(ScheduledPollOutcome.Status.class);
    for (ScheduledPollOutcome.Status status : ScheduledPollOutcome.Status.values()) {
      counters.put(
          status,
          Counter.builder(METRIC_SCHEDULER_POLLS)
              .description("OpenSky credit-budget scheduler poll decisions by status")
              .tag("status", status.name().toLowerCase())
              .register(meterRegistry));
    }
    this.outcomeCounters = counters;

    Gauge.builder(METRIC_BUDGET_REMAINING, this, s -> s.state.remainingCredits())
        .description("Tracked remaining OpenSky API credits for the current UTC day")
        .register(meterRegistry);

    Gauge.builder(METRIC_BUDGET_SPENT_TODAY, this, s -> s.state.spentCreditsToday())
        .description("OpenSky API credits consumed during the current UTC day")
        .register(meterRegistry);

    Gauge.builder(
            METRIC_BUDGET_INTERVAL_SECONDS, this, s -> s.state.currentInterval().toSeconds())
        .description("Current dynamic OpenSky polling interval in seconds")
        .baseUnit("seconds")
        .register(meterRegistry);

    Gauge.builder(METRIC_PAUSE_REMAINING_SECONDS, this, OpenSkyCreditBudgetScheduler::pauseSeconds)
        .description("Remaining seconds in an active HTTP 429 Retry-After pause")
        .baseUnit("seconds")
        .register(meterRegistry);
  }

  /**
   * Evaluates rate-limit pauses, daily quota limits, and dynamic pacing, executing at most one
   * OpenSky {@code /states/all} poll when eligible.
   */
  public ScheduledPollOutcome pollIfDue() {
    lock.lock();
    try {
      Instant now = clock.instant();
      rollOverUtcDayIfNeeded(now);

      // 1. Honor any active HTTP 429 Retry-After pause (including pauses persisted before restart).
      if (state.isRateLimitPausedAt(now)) {
        return recordOutcome(
            ScheduledPollOutcome.Status.PAUSED_RATE_LIMIT, Optional.empty(), state.pausedUntil());
      }

      // 2. Enforce strict daily safety ceiling (< 90% of daily quota) before spending a credit.
      if (!canAffordAnotherPoll(state)) {
        Instant nextMidnight = nextUtcMidnight(now);
        if (!Objects.equals(state.nextEligiblePollAt(), nextMidnight)) {
          state =
              new CreditBudgetSnapshot(
                  state.utcDay(),
                  state.dailyQuota(),
                  state.spentCreditsToday(),
                  state.remainingCredits(),
                  state.lastPollAt(),
                  nextMidnight,
                  null,
                  state.currentInterval());
          budgetStore.save(state);
          log.warn(
              "OpenSky daily credit ceiling reached (spent={}/{}, remaining={}); pausing until {}",
              state.spentCreditsToday(),
              state.dailyQuota(),
              state.remainingCredits(),
              nextMidnight);
        }
        return recordOutcome(
            ScheduledPollOutcome.Status.PAUSED_QUOTA_CAP, Optional.empty(), nextMidnight);
      }

      // 3. Respect active dynamic polling cadence.
      if (state.nextEligiblePollAt() != null && now.isBefore(state.nextEligiblePollAt())) {
        return recordOutcome(
            ScheduledPollOutcome.Status.SKIPPED_INTERVAL,
            Optional.empty(),
            state.nextEligiblePollAt());
      }

      // 4. Execute live poll and reconcile remaining quota & dynamic slowdown.
      try {
        OpenSkyPollResult pollResult = stateClient.fetchStates(boundingBox);
        Instant completedAt = clock.instant();

        int newSpent = state.spentCreditsToday() + costPerPoll;
        int localRemaining = Math.max(0, state.remainingCredits() - costPerPoll);
        int reconciledRemaining = localRemaining;

        if (pollResult.rateLimitRemaining().isPresent()) {
          int providerRemaining = Math.max(0, pollResult.rateLimitRemaining().getAsInt());
          // Always adopt the more conservative (lower) balance so external or pre-restart usage
          // is immediately reflected and we can never overestimate remaining quota.
          reconciledRemaining = Math.min(localRemaining, providerRemaining);
          int impliedSpent = Math.max(0, properties.dailyQuota() - providerRemaining);
          newSpent = Math.max(newSpent, impliedSpent);
        }

        Duration nextInterval = computeNextInterval(completedAt, newSpent, reconciledRemaining);
        Instant nextEligible =
            canAfford(newSpent, reconciledRemaining)
                ? completedAt.plus(nextInterval)
                : nextUtcMidnight(completedAt);

        state =
            new CreditBudgetSnapshot(
                utcDateOf(completedAt),
                properties.dailyQuota(),
                newSpent,
                reconciledRemaining,
                completedAt,
                nextEligible,
                null,
                nextInterval);
        budgetStore.save(state);
        if (feedHealthMonitor != null) {
          feedHealthMonitor.recordSuccess(completedAt);
        }

        return recordOutcome(
            ScheduledPollOutcome.Status.EXECUTED, Optional.of(pollResult), nextEligible);
      } catch (OpenSkyRateLimitException ex) {
        Instant failedAt = clock.instant();
        Duration retryAfter =
            ex.retryAfter()
                .filter(d -> !d.isZero() && !d.isNegative())
                .orElse(properties.defaultRetryAfter());
        Instant pausedUntil = failedAt.plus(retryAfter);

        state =
            new CreditBudgetSnapshot(
                state.utcDay(),
                state.dailyQuota(),
                state.spentCreditsToday(),
                state.remainingCredits(),
                state.lastPollAt(),
                pausedUntil,
                pausedUntil,
                state.currentInterval());
        budgetStore.save(state);
        if (feedHealthMonitor != null) {
          feedHealthMonitor.recordFailure(failedAt, ex.getMessage());
        }

        log.warn(
            "OpenSky returned HTTP 429 Too Many Requests; pausing polling for {}s until {}",
            retryAfter.toSeconds(),
            pausedUntil);
        return recordOutcome(
            ScheduledPollOutcome.Status.RATE_LIMITED, Optional.empty(), pausedUntil);
      } catch (OpenSkyApiException | OpenSkyTokenException ex) {
        Instant failedAt = clock.instant();
        Instant nextEligible = failedAt.plus(state.currentInterval());
        state =
            new CreditBudgetSnapshot(
                state.utcDay(),
                state.dailyQuota(),
                state.spentCreditsToday(),
                state.remainingCredits(),
                state.lastPollAt(),
                nextEligible,
                null,
                state.currentInterval());
        budgetStore.save(state);
        if (feedHealthMonitor != null) {
          feedHealthMonitor.recordFailure(failedAt, ex.getMessage());
        }

        log.warn("OpenSky poll failed ({}); next attempt at {}", ex.getMessage(), nextEligible);
        return recordOutcome(ScheduledPollOutcome.Status.FAILED, Optional.empty(), nextEligible);
      }
    } finally {
      lock.unlock();
    }
  }

  /** Returns the latest immutable credit-budget snapshot. */
  public CreditBudgetSnapshot snapshot() {
    return state;
  }

  /** Returns remaining seconds in any active HTTP 429 pause, or {@code 0}. */
  public double pauseSeconds() {
    Instant pausedUntil = state.pausedUntil();
    if (pausedUntil == null) {
      return 0.0;
    }
    long seconds = Duration.between(clock.instant(), pausedUntil).toSeconds();
    return Math.max(0L, seconds);
  }

  private CreditBudgetSnapshot loadOrInitializeState(Instant now) {
    LocalDate today = utcDateOf(now);
    Optional<CreditBudgetSnapshot> persisted = budgetStore.load();
    if (persisted.isEmpty()) {
      return CreditBudgetSnapshot.freshForDay(
          today, properties.dailyQuota(), properties.baseInterval());
    }

    CreditBudgetSnapshot loaded = persisted.get();
    if (loaded.utcDay().equals(today)) {
      log.info(
          "Restored OpenSky credit budget for {} (spent={}, remaining={}, pausedUntil={})",
          loaded.utcDay(),
          loaded.spentCreditsToday(),
          loaded.remainingCredits(),
          loaded.pausedUntil());
      return loaded;
    }

    // New UTC day after restart: reset daily spend, but keep any 429 pause still active across midnight.
    Instant activePause = loaded.isRateLimitPausedAt(now) ? loaded.pausedUntil() : null;
    return new CreditBudgetSnapshot(
        today,
        properties.dailyQuota(),
        0,
        properties.dailyQuota(),
        null,
        activePause,
        activePause,
        properties.baseInterval());
  }

  private void rollOverUtcDayIfNeeded(Instant now) {
    LocalDate today = utcDateOf(now);
    if (!today.equals(state.utcDay())) {
      Instant activePause = state.isRateLimitPausedAt(now) ? state.pausedUntil() : null;
      state =
          new CreditBudgetSnapshot(
              today,
              properties.dailyQuota(),
              0,
              properties.dailyQuota(),
              null,
              activePause,
              activePause,
              properties.baseInterval());
      budgetStore.save(state);
      log.info(
          "Rolled over OpenSky daily credit budget to UTC day {} (quota={})",
          today,
          properties.dailyQuota());
    }
  }

  private boolean canAffordAnotherPoll(CreditBudgetSnapshot snapshot) {
    return canAfford(snapshot.spentCreditsToday(), snapshot.remainingCredits());
  }

  private boolean canAfford(int spentCreditsToday, int remainingCredits) {
    boolean withinRemainingReserve = (remainingCredits - safetyReserveCredits) >= costPerPoll;
    boolean withinDailySpendCap = (spentCreditsToday + costPerPoll) <= maxUsableCredits;
    return withinRemainingReserve && withinDailySpendCap;
  }

  /**
   * Computes the next polling interval so remaining usable credits stretch smoothly across the rest
   * of the UTC day and proactively slow down once remaining credits fall to or below the throttle
   * threshold.
   */
  private Duration computeNextInterval(Instant now, int spentToday, int remainingCredits) {
    Duration base = properties.baseInterval();
    int usableByRemaining = Math.max(0, remainingCredits - safetyReserveCredits);
    int usableByCap = Math.max(0, maxUsableCredits - spentToday);
    int remainingUsable = Math.min(usableByRemaining, usableByCap);

    int pollsRemaining = remainingUsable / costPerPoll;
    if (pollsRemaining <= 0) {
      return base;
    }

    long secondsLeftInDay = Math.max(1L, Duration.between(now, nextUtcMidnight(now)).toSeconds());
    // Ceiling division so paced polls stay comfortably inside the remaining UTC day budget.
    long pacedSeconds = (secondsLeftInDay + pollsRemaining - 1L) / pollsRemaining;

    long chosenSeconds = Math.max(base.toSeconds(), pacedSeconds);
    if (remainingCredits <= throttleRemainingThreshold) {
      long minThrottledSeconds = base.toSeconds() * properties.minThrottledMultiplier();
      chosenSeconds = Math.max(chosenSeconds, minThrottledSeconds);
    }

    return Duration.ofSeconds(chosenSeconds);
  }

  private ScheduledPollOutcome recordOutcome(
      ScheduledPollOutcome.Status status,
      Optional<OpenSkyPollResult> result,
      Instant nextEligiblePollAt) {
    outcomeCounters.get(status).increment();
    return new ScheduledPollOutcome(status, result, nextEligiblePollAt, state);
  }

  private static LocalDate utcDateOf(Instant instant) {
    return instant.atZone(ZoneOffset.UTC).toLocalDate();
  }

  private static Instant nextUtcMidnight(Instant instant) {
    return utcDateOf(instant).plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
  }
}
