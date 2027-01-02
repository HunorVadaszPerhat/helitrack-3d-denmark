package dk.helitrack.application.offshore;

import dk.helitrack.application.offshore.ShiftLog.LastSeen;
import dk.helitrack.application.offshore.ShiftLog.LoggedPhase;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.offshore.AlertingRules.Cause;
import dk.helitrack.domain.offshore.AlertingRules.Start;
import dk.helitrack.domain.offshore.FlightPlan;
import dk.helitrack.domain.offshore.OffshoreFlight;
import dk.helitrack.domain.offshore.Place;
import dk.helitrack.domain.offshore.RouteStop;
import dk.helitrack.domain.offshore.SearchConditions;
import dk.helitrack.domain.offshore.SearchObject;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Says in words what an entry of the log means (Sub-Task 3.5.6). All times are UTC. */
final class FlightStory {

  private static final DateTimeFormatter TIME =
      DateTimeFormatter.ofPattern("HH:mm'Z'", Locale.ROOT).withZone(ZoneOffset.UTC);
  private static final DateTimeFormatter DAY_AND_TIME =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm'Z'", Locale.ROOT).withZone(ZoneOffset.UTC);

  /** A phase that was noticed later than this was missed by a service that was down. */
  private static final Duration IN_TIME = Duration.ofMinutes(1);

  private FlightStory() {}

  /**
   * @param before the version before, or null for the first one
   */
  static String of(OffshoreFlight before, OffshoreFlight flight) {
    Instant day = flight.changedAt();
    if (before == null) {
      return "Plan filed: "
          + route(flight.plan())
          + ", departure "
          + time(flight.plan().plannedDeparture(), day)
          + ", "
          + fuel(flight.plan())
          + ", "
          + onBoard(flight.plan());
    }
    if (flight.status() != before.status()) {
      return switch (flight.status()) {
        case ACTIVE ->
            "Took off from "
                + flight.place(0).name()
                + " at "
                + time(flight.departedAt(), day)
                + next(flight);
        case ARRIVED ->
            "Arrived at "
                + flight.place(flight.plan().stops().size()).name()
                + " at "
                + time(flight.closedAt(), day);
        case CANCELLED -> "Cancelled";
        case PLANNED -> "Planned";
      };
    }
    if (flight.report() == null) {
      return changes(before.plan(), flight.plan(), day);
    }
    String at = " at " + time(flight.progress().lastReportAt(), day);
    String here = flight.place(flight.progress().reached()).name();
    return switch (flight.report()) {
      case POSITION -> "Passed " + here + at + next(flight);
      case LANDING -> "Landed at " + here + at;
      case TAKE_OFF -> "Took off from " + here + at + next(flight);
      case OPERATIONS_NORMAL -> "Operations normal" + at + next(flight);
      case RADAR_SERVICE_ON -> "Radar service began" + at + next(flight);
      case RADAR_SERVICE_OFF -> "Radar service ended" + at + next(flight);
      case CONFIRMED_SAFE -> "Safe without doubt" + at + next(flight);
      case NO_CONTACT ->
          "Called, but no answer. First attempt at "
              + time(flight.progress().noContactSince(), day);
    };
  }

  static String phase(LoggedPhase logged) {
    PhaseStart entry = logged.start();
    Start start = entry.start();
    Instant day = entry.noticedAt();
    String cause =
        switch (start.cause()) {
          case MISSED_CALL -> "the call expected at " + time(entry.expectedAt(), day) + " is missing";
          case NO_CONTACT -> "nobody has answered";
          case FUEL -> "the fuel has ended by the plan";
        };
    Duration late = Duration.between(start.since(), entry.noticedAt());
    return start.phase()
        + " ("
        + start.phase().code()
        + ") since "
        + time(start.since(), day)
        + ": "
        + cause
        + (late.compareTo(IN_TIME) > 0 ? ". Noticed " + late.toMinutes() + " min later" : "")
        + ". "
        + seen(logged.lastSeen(), day);
  }

  static String seen(LastSeen seen, Instant day) {
    return seen == null
        ? "No position from the air picture in the log"
        : "Last seen at " + position(seen.position()) + " at " + time(seen.at(), day);
  }

  static String search(SearchConditions entered, Instant day) {
    SearchConditions.Wind wind = entered.wind();
    SearchConditions.Current current = entered.current();
    SearchConditions.Position position = entered.position();
    return Stream.of(
            entered.object() == SearchObject.LIFE_RAFT ? "life raft" : "person in the water",
            wind == null
                ? "wind from the weather station"
                : String.format(Locale.ROOT, "wind from %03.0f° %.0f kt", wind.fromDegrees(), wind.knots()),
            current == null
                ? "current unknown"
                : String.format(
                    Locale.ROOT,
                    "current towards %03.0f° %.1f kt",
                    current.towardsDegrees(),
                    current.knots()),
            position == null
                ? null
                : position(position.position())
                    + " at "
                    + time(position.at(), day)
                    + String.format(Locale.ROOT, ", error %.1f NM", position.errorNm()))
        .filter(Objects::nonNull)
        .collect(Collectors.joining(", "));
  }

  static String route(FlightPlan plan) {
    return Stream.concat(Stream.of(plan.departure()), plan.stops().stream().map(RouteStop::place))
        .map(Place::name)
        .collect(Collectors.joining(" → "));
  }

  static String onBoard(FlightPlan plan) {
    return plan.peopleOnBoard() == null
        ? "number on board unknown"
        : plan.peopleOnBoard() + " on board";
  }

  /** ", ETA Alpha 10:20Z" */
  static String next(OffshoreFlight flight) {
    int next = flight.progress().reached() + 1;
    return ", ETA " + flight.place(next).name() + " " + time(flight.eta(next), flight.changedAt());
  }

  /** With the date if it is another day, as around midnight. */
  static String time(Instant time, Instant day) {
    boolean sameDay =
        time.atOffset(ZoneOffset.UTC).toLocalDate().equals(day.atOffset(ZoneOffset.UTC).toLocalDate());
    return (sameDay ? TIME : DAY_AND_TIME).format(time);
  }

  static String position(Wgs84Position position) {
    return String.format(
        Locale.ROOT,
        "%.4f° %s %.4f° %s",
        Math.abs(position.latitudeDegrees()),
        position.latitudeDegrees() < 0 ? "S" : "N",
        Math.abs(position.longitudeDegrees()),
        position.longitudeDegrees() < 0 ? "W" : "E");
  }

  private static String fuel(FlightPlan plan) {
    return plan.enduranceMinutes() == null
        ? "endurance unknown"
        : "endurance " + plan.enduranceMinutes() + " min";
  }

  private static String changes(FlightPlan before, FlightPlan plan, Instant day) {
    List<String> changes = new ArrayList<>();
    if (!before.callsign().equals(plan.callsign())) {
      changes.add("callsign was " + before.callsign().value());
    }
    if (before.provenance() != plan.provenance()) {
      changes.add("source was " + before.provenance());
    }
    if (!before.plannedDeparture().equals(plan.plannedDeparture())) {
      changes.add("departure " + time(plan.plannedDeparture(), day));
    }
    if (!before.departure().equals(plan.departure()) || !before.stops().equals(plan.stops())) {
      changes.add(
          "route "
              + route(plan)
              + " after "
              + plan.stops().stream()
                  .map(stop -> String.valueOf(stop.minutesFromDeparture()))
                  .collect(Collectors.joining(", "))
              + " min");
    }
    if (!Objects.equals(before.enduranceMinutes(), plan.enduranceMinutes())) {
      changes.add(fuel(plan) + ", was " + known(before.enduranceMinutes()));
    }
    if (!Objects.equals(before.peopleOnBoard(), plan.peopleOnBoard())) {
      changes.add(onBoard(plan) + ", was " + known(before.peopleOnBoard()));
    }
    if (!Objects.equals(before.cruiseKnots(), plan.cruiseKnots())) {
      changes.add("cruise airspeed " + known(plan.cruiseKnots()) + " kt");
    }
    return changes.isEmpty()
        ? "Plan saved without a change"
        : "Plan changed: " + String.join("; ", changes);
  }

  private static String known(Integer value) {
    return value == null ? "unknown" : value.toString();
  }

  /** The cause is over when the aircraft is heard; that of {@link Cause#FUEL} with a landing. */
  static boolean isOver(PhaseStart phase, OffshoreFlight then, OffshoreFlight now) {
    if (now.status() != OffshoreFlight.Status.ACTIVE) {
      return true;
    }
    return phase.start().cause() == Cause.FUEL
        ? now.progress().onDeck() || !now.fuelUntil().equals(phase.start().since())
        : !now.progress().lastReportAt().equals(then.progress().lastReportAt());
  }
}
