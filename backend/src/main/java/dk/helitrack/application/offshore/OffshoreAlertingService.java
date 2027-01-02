package dk.helitrack.application.offshore;

import dk.helitrack.application.alert.AlertLifecycleService;
import dk.helitrack.domain.alert.AlertCategory;
import dk.helitrack.domain.alert.AlertSeverity;
import dk.helitrack.domain.alert.AlertState;
import dk.helitrack.domain.alert.OperationalAlert;
import dk.helitrack.domain.offshore.AlertingPhase;
import dk.helitrack.domain.offshore.AlertingRules;
import dk.helitrack.domain.offshore.AlertingRules.Assessment;
import dk.helitrack.domain.offshore.AlertingRules.Cause;
import dk.helitrack.domain.offshore.AlertingRules.Start;
import dk.helitrack.domain.offshore.FlightMonitor;
import dk.helitrack.domain.offshore.FlightMonitor.ExpectedCall;
import dk.helitrack.domain.offshore.OffshoreFlight;
import dk.helitrack.domain.offshore.OffshoreFlight.Status;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Starts the alerting phases of offshore flights, and raises an alert for each (Sub-Task 3.5.3).
 *
 * <p>{@link #evaluate()} works on what is in memory. {@link #synchronize()} talks to the database.
 * They run on two threads, because a database that does not answer must not delay a phase. Without
 * it nobody can enter a report either, so the last known flights are still right.
 */
public final class OffshoreAlertingService {

  private static final Logger log = LoggerFactory.getLogger(OffshoreAlertingService.class);

  /** Older than this, the flights in memory may be wrong, and the operator has to know. */
  static final Duration FLIGHTS_CURRENT_FOR = Duration.ofSeconds(10);

  /** A phase that was noticed later than this was missed by a service that was down. */
  private static final Duration IN_TIME = Duration.ofSeconds(5);

  /**
   * A flight in one of the phases.
   *
   * @param alertId for acknowledging it
   */
  public record FlightInPhase(
      String alertId,
      boolean acknowledged,
      OffshoreFlight flight,
      ExpectedCall call,
      Assessment assessment) {}

  /**
   * Result of one round.
   *
   * @param evaluatedAt null before the first round
   * @param flightsCurrent false if the flights could not be read lately, or never
   * @param activeFlights number of flights that are followed
   * @param inPhase most serious first
   */
  public record AlertingStatus(
      Instant evaluatedAt, boolean flightsCurrent, int activeFlights, List<FlightInPhase> inPhase) {}

  private record Key(UUID flightId, AlertingPhase phase, Instant since) {}

  private record Raised(Key key, OperationalAlert alert) {}

  private record Known(List<OffshoreFlight> active, Instant readAt) {}

  private final OffshoreFlightLog flights;
  private final FlightMonitor monitor;
  private final AlertingRules rules;
  private final AlertLifecycleService alerts;
  private final Clock clock;

  /** Phases that have started, but are not in the database yet. */
  private final Map<Key, PhaseStart> unrecorded = new ConcurrentHashMap<>();

  /** The same for who has acknowledged them. */
  private final Queue<PhaseAcknowledged> unrecordedAcknowledged = new ConcurrentLinkedQueue<>();

  private final Set<Key> noticed = ConcurrentHashMap.newKeySet();
  private final Set<PhaseAcknowledged> acknowledged = ConcurrentHashMap.newKeySet();
  private final Map<UUID, Raised> raised = new HashMap<>();

  /** Only the thread of {@link #synchronize()} uses it. */
  private boolean databaseDown;

  private volatile Known known = new Known(List.of(), null);
  private volatile AlertingStatus status = new AlertingStatus(null, false, 0, List.of());

  public OffshoreAlertingService(
      OffshoreFlightLog flights,
      FlightMonitor monitor,
      AlertingRules rules,
      AlertLifecycleService alerts,
      Clock clock) {
    this.flights = Objects.requireNonNull(flights, "flights must not be null");
    this.monitor = Objects.requireNonNull(monitor, "monitor must not be null");
    this.rules = Objects.requireNonNull(rules, "rules must not be null");
    this.alerts = Objects.requireNonNull(alerts, "alerts must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public AlertingStatus status() {
    return status;
  }

  /** The flights that are followed, as of the last time that the database has answered. */
  List<OffshoreFlight> activeFlights() {
    return known.active();
  }

  /**
   * Reads the active flights, and records the phases that have started since the last time.
   *
   * @return false if the database does not answer; everything is tried again next time
   */
  public boolean synchronize() {
    Instant now = clock.instant();
    try {
      List<OffshoreFlight> active =
          flights.findOpenOrClosedAfter(now).stream()
              .filter(flight -> flight.status() == Status.ACTIVE)
              .toList();
      known = new Known(active, now);
      List<Key> inOrder =
          unrecorded.keySet().stream()
              .sorted(Comparator.comparing(Key::since).thenComparing(Key::phase))
              .toList();
      for (Key key : inOrder) {
        flights.recordPhase(unrecorded.get(key));
        unrecorded.remove(key);
      }
      while (!unrecordedAcknowledged.isEmpty()) {
        flights.recordAcknowledged(unrecordedAcknowledged.peek());
        unrecordedAcknowledged.remove();
      }
      if (databaseDown) {
        log.info("Offshore alerting has the database again");
        databaseDown = false;
      }
      return true;
    } catch (RuntimeException ex) {
      if (!databaseDown) {
        log.warn("Offshore alerting goes on without the database: {}", ex.toString());
        databaseDown = true;
      }
      return false;
    }
  }

  /** One round, about once per second. */
  public synchronized void evaluate() {
    Instant now = clock.instant();
    Known current = known;
    List<FlightInPhase> inPhase = new ArrayList<>();
    for (OffshoreFlight flight : current.active()) {
      ExpectedCall call = monitor.nextCall(flight).orElseThrow();
      Assessment assessment = rules.assess(flight, call, now);
      assessment.started().forEach(start -> notice(flight, call, start, now));
      if (assessment.current() != null) {
        OperationalAlert alert = alert(flight, call, assessment.current(), now);
        inPhase.add(
            new FlightInPhase(
                alert.id(), alert.state() == AlertState.ACKNOWLEDGED, flight, call, assessment));
      }
    }
    clearAlertsExcept(
        inPhase.stream().map(each -> each.flight().id()).collect(Collectors.toSet()), now);
    Set<UUID> active =
        current.active().stream().map(OffshoreFlight::id).collect(Collectors.toSet());
    noticed.removeIf(key -> !active.contains(key.flightId()));
    acknowledged.removeIf(entry -> !active.contains(entry.flightId()));

    inPhase.sort(
        Comparator.comparing((FlightInPhase each) -> each.assessment().current().phase())
            .reversed()
            .thenComparing(each -> each.assessment().current().since()));
    boolean flightsCurrent =
        current.readAt() != null
            && Duration.between(current.readAt(), now).compareTo(FLIGHTS_CURRENT_FOR) <= 0;
    status =
        new AlertingStatus(now, flightsCurrent, current.active().size(), List.copyOf(inPhase));
  }

  private void notice(OffshoreFlight flight, ExpectedCall call, Start start, Instant now) {
    Key key = new Key(flight.id(), start.phase(), start.since());
    if (!noticed.add(key)) {
      return;
    }
    unrecorded.put(
        key,
        new PhaseStart(
            flight.id(),
            flight.version(),
            start,
            call.at(),
            now.truncatedTo(ChronoUnit.MICROS)));
    Duration late = Duration.between(start.since(), now);
    log.warn(
        "Offshore flight {} [{}] is in the {} phase ({}) since {}: {}{}",
        flight.plan().callsign().value(),
        flight.plan().provenance(),
        start.phase(),
        start.phase().code(),
        start.since(),
        reason(flight, call, start),
        late.compareTo(IN_TIME) > 0 ? ", noticed " + late.toSeconds() + " s later" : "");
  }

  /** Every phase is an alert of its own, so it has to be acknowledged again. */
  private OperationalAlert alert(
      OffshoreFlight flight, ExpectedCall call, Start start, Instant now) {
    String key = "OFFSHORE-" + flight.id() + "-" + start.phase();
    Raised before = raised.get(flight.id());
    if (before != null && !before.alert().correlationKey().equals(key)) {
      clear(before, now);
    }
    OperationalAlert alert =
        alerts.raise(
            key,
            AlertCategory.OFFSHORE,
            start.phase() == AlertingPhase.UNCERTAINTY
                ? AlertSeverity.CAUTION
                : AlertSeverity.CRITICAL,
            reason(flight, call, start),
            Map.of(
                "callsign", flight.plan().callsign().value(),
                "provenance", flight.plan().provenance().name(),
                "phase", start.phase().code(),
                "since", start.since().toString(),
                "expectedAt", call.at().toString(),
                "peopleOnBoard", flight.plan().peopleOnBoard().toString()),
            now);
    Raised present = new Raised(new Key(flight.id(), start.phase(), start.since()), alert);
    raised.put(flight.id(), present);
    noticeAcknowledged(present.key(), alert);
    return alert;
  }

  private void clear(Raised over, Instant now) {
    // It can have been acknowledged since the last round.
    alerts
        .clear(over.alert().id(), now)
        .ifPresent(cleared -> noticeAcknowledged(over.key(), cleared));
  }

  private void noticeAcknowledged(Key key, OperationalAlert alert) {
    if (alert.acknowledgedBy() == null) {
      return;
    }
    // The alert takes any text. One that the database refuses would block all the others.
    String by = alert.acknowledgedBy().replaceAll("\\p{Cntrl}+", " ").strip();
    PhaseAcknowledged entry =
        new PhaseAcknowledged(
            key.flightId(),
            key.phase(),
            key.since(),
            by.substring(0, Math.min(by.length(), OffshoreFlight.MAX_OPERATOR_LENGTH)),
            alert.acknowledgedAt().truncatedTo(ChronoUnit.MICROS));
    if (acknowledged.add(entry)) {
      unrecordedAcknowledged.add(entry);
    }
  }

  private void clearAlertsExcept(Set<UUID> inPhase, Instant now) {
    raised
        .entrySet()
        .removeIf(
            entry -> {
              if (inPhase.contains(entry.getKey())) {
                return false;
              }
              clear(entry.getValue(), now);
              log.info("Offshore alert {} is over", entry.getValue().alert().id());
              return true;
            });
  }

  private static String reason(OffshoreFlight flight, ExpectedCall call, Start start) {
    if (start.cause() == Cause.FUEL) {
      return "the fuel lasted until " + flight.fuelUntil() + " by the plan, and no landing is known";
    }
    String missing = call.kind() + " expected at " + call.at();
    return start.cause() == Cause.NO_CONTACT
        ? "no answer since " + start.since() + ", next " + missing
        : missing + ", nothing heard";
  }
}
