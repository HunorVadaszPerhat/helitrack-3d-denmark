package dk.helitrack.domain.offshore;

import dk.helitrack.domain.offshore.FlightMonitor.CallKind;
import dk.helitrack.domain.offshore.FlightMonitor.ExpectedCall;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * When each alerting phase starts (Sub-Task 3.5.3, {@code HT-OFF-02}).
 *
 * <p>The start follows from the recorded flight alone. Whoever asks later gets the same time, so a
 * service that was down finds the phases that it has missed.
 *
 * @param enRoute after a missed call on the way
 * @param landing after a missed arrival message
 */
public record AlertingRules(PhaseTimes enRoute, PhaseTimes landing) {

  /** Time from the expected call to the start of each phase. */
  public record PhaseTimes(Duration uncertainty, Duration alert, Duration distress) {

    public PhaseTimes {
      if (uncertainty.isNegative()
          || alert.compareTo(uncertainty) < 0
          || distress.compareTo(alert) < 0) {
        throw new IllegalArgumentException(
            "Alerting phases must start in order: uncertainty, alert, distress");
      }
    }

    static PhaseTimes minutes(int uncertainty, int alert, int distress) {
      return new PhaseTimes(
          Duration.ofMinutes(uncertainty), Duration.ofMinutes(alert), Duration.ofMinutes(distress));
    }
  }

  public enum Cause {
    /** A call is overdue. */
    MISSED_CALL,
    /** The operations room has called, and nobody answered. */
    NO_CONTACT,
    /** By the plan, the fuel is used up, and the aircraft is not known to have landed. */
    FUEL
  }

  public record Start(AlertingPhase phase, Cause cause, Instant since) {}

  /**
   * @param started phases that have started, in order; empty if all is well
   * @param next the phase that starts next if nothing is heard, the most serious one if several start
   *     together; null in distress
   */
  public record Assessment(List<Start> started, Start next) {

    public Assessment {
      started = List.copyOf(started);
    }

    /** The present phase, or null if all is well. */
    public Start current() {
      return started.isEmpty() ? null : started.getLast();
    }
  }

  /**
   * AIP Denmark ENR 1.1, 8.4 (page of 25 JAN 2024, still valid in AIRAC AMDT 12/26). The alert phase
   * starts "within" 3 or 5 minutes of the expected time. So by then at the latest, together with an
   * uncertainty phase that no call attempt has started earlier.
   */
  public static final AlertingRules DENMARK =
      new AlertingRules(PhaseTimes.minutes(3, 3, 10), PhaseTimes.minutes(5, 5, 10));

  /**
   * @param flight an active one
   * @param call what is expected from it next
   */
  public Assessment assess(OffshoreFlight flight, ExpectedCall call, Instant now) {
    PhaseTimes times = call.kind() == CallKind.ARRIVAL ? landing : enRoute;
    Start uncertainty = missed(AlertingPhase.UNCERTAINTY, call, times.uncertainty());
    Instant noContact = flight.progress().noContactSince();
    if (noContact != null && noContact.isBefore(uncertainty.since())) {
      uncertainty = new Start(AlertingPhase.UNCERTAINTY, Cause.NO_CONTACT, noContact);
    }
    Start alert = missed(AlertingPhase.ALERT, call, times.alert());
    Start distress = missed(AlertingPhase.DISTRESS, call, times.distress());
    if (!flight.progress().onDeck() && flight.fuelUntil().isBefore(distress.since())) {
      distress = new Start(AlertingPhase.DISTRESS, Cause.FUEL, flight.fuelUntil());
    }

    List<Start> started = new ArrayList<>();
    Start next = null;
    for (Start start : List.of(uncertainty, alert, distress)) {
      // Distress can come first, when the fuel ends. The lesser phases mean nothing after that.
      if (start.since().isAfter(distress.since())) {
        continue;
      }
      if (!start.since().isAfter(now)) {
        started.add(start);
      } else if (next == null || start.since().equals(next.since())) {
        next = start;
      }
    }
    return new Assessment(started, next);
  }

  private static Start missed(AlertingPhase phase, ExpectedCall call, Duration after) {
    return new Start(phase, Cause.MISSED_CALL, call.at().plus(after));
  }
}
