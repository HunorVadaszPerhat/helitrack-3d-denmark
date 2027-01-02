package dk.helitrack.application.offshore;

import dk.helitrack.application.traffic.ApiErrorCode;
import dk.helitrack.domain.offshore.FlightMonitor;
import dk.helitrack.domain.offshore.FlightPlan;
import dk.helitrack.domain.offshore.FlightReport;
import dk.helitrack.domain.offshore.OffshoreFlight;
import dk.helitrack.domain.offshore.OffshoreFlight.Status;
import dk.helitrack.domain.offshore.Progress;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Offshore flights from the plan to the arrival message (Sub-Task 3.5.1).
 *
 * <p>Nothing is kept in memory. What the database has is the truth, also after a restart, and a step
 * that cannot be stored has not happened.
 */
public final class OffshoreFlightService {

  private static final Logger log = LoggerFactory.getLogger(OffshoreFlightService.class);

  /** Closed flights stay in the list for this long. */
  static final Duration SHOW_CLOSED = Duration.ofHours(24);

  private final OffshoreFlightLog flights;
  private final FlightMonitor monitor;
  private final Clock clock;

  /** Without it, two flights with one callsign could go active at the same moment. */
  private final ReentrantLock changing = new ReentrantLock();

  public OffshoreFlightService(
      OffshoreFlightLog flights, FlightMonitor monitor, Clock clock) {
    this.flights = Objects.requireNonNull(flights, "flights must not be null");
    this.monitor = Objects.requireNonNull(monitor, "monitor must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  /** Active flights first, then planned ones, then those closed in the last 24 hours. */
  public List<OffshoreFlight> list() {
    return current().stream()
        .sorted(
            Comparator.comparing((OffshoreFlight flight) -> order(flight.status()))
                .thenComparing(OffshoreFlight::departure)
                .thenComparing(flight -> flight.plan().callsign().value()))
        .toList();
  }

  public OffshoreFlight file(FlightPlan plan, String operator) {
    return store(() -> OffshoreFlight.file(plan, operator, now()));
  }

  /**
   * @param version the version on the operator's screen; an old screen cannot undo what a colleague
   *     has entered. The same holds for every step below.
   */
  public OffshoreFlight revise(UUID id, int version, FlightPlan plan, String operator) {
    return change(
        id,
        version,
        flight -> {
          OffshoreFlight revised = flight.revise(plan, operator, now());
          refuseToHideOverdue(flight, revised);
          return revised;
        });
  }

  /**
   * A new plan is not a sign of life. So while an aircraft is missing, a later ETA or more fuel must
   * not end an alerting phase or put it off (Sub-Task 3.5.3).
   */
  private void refuseToHideOverdue(OffshoreFlight before, OffshoreFlight revised) {
    if (before.status() != Status.ACTIVE) {
      return;
    }
    Instant now = now();
    Instant expected = monitor.nextCall(before).orElseThrow().at();
    Progress progress = before.progress();
    // Heard after the fuel should have ended: then the endurance was wrong, and can be corrected.
    boolean fuelEnded =
        !progress.onDeck()
            && before.fuelUntil().isBefore(now)
            && progress.lastReportAt().isBefore(before.fuelUntil());
    boolean missing =
        expected.isBefore(now) || progress.noContactSince() != null || fuelEnded;
    boolean putsOff =
        monitor.nextCall(revised).orElseThrow().at().isAfter(expected)
            || revised.fuelUntil().isAfter(before.fuelUntil());
    if (missing && putsOff) {
      throw new IllegalStateException(
          before.plan().callsign().value()
              + " is missing, and this change would put off the alarm. Record a report first");
    }
  }

  /** Refuses a flight without endurance or number on board. */
  public OffshoreFlight depart(UUID id, int version, Instant takeOff, String operator) {
    return change(
        id,
        version,
        flight -> {
          OffshoreFlight active = flight.depart(takeOff, operator, now());
          refuseSecondActive(active);
          return active;
        });
  }

  /** What the crew reported on the way (Sub-Task 3.5.2). */
  public OffshoreFlight report(UUID id, int version, FlightReport report, String operator) {
    return change(id, version, flight -> flight.report(report, operator, now()));
  }

  public OffshoreFlight arrive(UUID id, int version, Instant arrival, String operator) {
    return change(id, version, flight -> flight.arrive(arrival, operator, now()));
  }

  public OffshoreFlight cancel(UUID id, int version, String operator) {
    return change(id, version, flight -> flight.cancel(operator, now()));
  }

  private OffshoreFlight change(UUID id, int version, UnaryOperator<OffshoreFlight> step) {
    changing.lock();
    try {
      OffshoreFlight flight =
          read(() -> flights.findNewest(id))
              .orElseThrow(
                  () ->
                      new OffshoreFlightException(
                          ApiErrorCode.HT_FLIGHT_NOT_FOUND, "There is no such flight", null));
      if (flight.version() != version) {
        throw changedByOther(flight);
      }
      return store(() -> step.apply(flight));
    } finally {
      changing.unlock();
    }
  }

  private OffshoreFlight store(Supplier<OffshoreFlight> step) {
    OffshoreFlight next;
    try {
      next = step.get();
    } catch (IllegalArgumentException ex) {
      throw new OffshoreFlightException(
          ApiErrorCode.HT_INVALID_FLIGHT_PLAN, ex.getMessage(), ex);
    } catch (IllegalStateException ex) {
      throw new OffshoreFlightException(
          ApiErrorCode.HT_FLIGHT_STEP_REFUSED, ex.getMessage(), ex);
    }
    boolean stored;
    try {
      stored = flights.append(next);
    } catch (RuntimeException ex) {
      throw new OffshoreFlightException(
          ApiErrorCode.HT_FLIGHT_LOG_UNAVAILABLE,
          "The change could not be recorded, so it was not made",
          ex);
    }
    if (!stored) {
      throw changedByOther(next);
    }
    log.info(
        "Offshore flight {} [{}] is {}, version {}{}, by {}",
        next.plan().callsign().value(),
        next.plan().provenance(),
        next.status(),
        next.version(),
        next.report() == null ? "" : ", reported " + next.report(),
        next.changedBy().replaceAll("\\p{Cntrl}", " "));
    return next;
  }

  /** The callsign is how a flight finds its aircraft, so only one of them can be in the air. */
  private void refuseSecondActive(OffshoreFlight active) {
    boolean taken =
        current().stream()
            .anyMatch(
                other ->
                    other.status() == Status.ACTIVE
                        && other.plan().callsign().equals(active.plan().callsign())
                        && other.plan().provenance() == active.plan().provenance());
    if (taken) {
      throw new IllegalStateException(
          "Another flight with the callsign "
              + active.plan().callsign().value()
              + " is active. Enter its arrival first");
    }
  }

  private List<OffshoreFlight> current() {
    return read(() -> flights.findOpenOrClosedAfter(now().minus(SHOW_CLOSED)));
  }

  private static <T> T read(Supplier<T> query) {
    try {
      return query.get();
    } catch (RuntimeException ex) {
      throw new OffshoreFlightException(
          ApiErrorCode.HT_FLIGHT_LOG_UNAVAILABLE, "The offshore flights cannot be read", ex);
    }
  }

  private static OffshoreFlightException changedByOther(OffshoreFlight flight) {
    return new OffshoreFlightException(
        ApiErrorCode.HT_FLIGHT_CHANGED,
        flight.plan().callsign().value()
            + " was changed by somebody else in the meantime. Look at it again",
        null);
  }

  private static int order(Status status) {
    return switch (status) {
      case ACTIVE -> 0;
      case PLANNED -> 1;
      case ARRIVED, CANCELLED -> 2;
    };
  }

  /** PostgreSQL stores microseconds. */
  private Instant now() {
    return clock.instant().truncatedTo(ChronoUnit.MICROS);
  }
}
