package dk.helitrack.application.offshore;

import dk.helitrack.application.offshore.ShiftLog.LastSeen;
import dk.helitrack.application.offshore.ShiftLog.Logged;
import dk.helitrack.application.offshore.ShiftLog.LoggedPhase;
import dk.helitrack.application.offshore.ShiftLog.LoggedSearch;
import dk.helitrack.application.offshore.ShiftLog.Records;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.offshore.AlertingRules.Start;
import dk.helitrack.domain.offshore.OffshoreFlight;
import dk.helitrack.domain.offshore.OffshoreFlight.Status;
import dk.helitrack.domain.offshore.SearchConditions;
import dk.helitrack.domain.offshore.ShiftNote;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * What has happened in a shift, and what the next one takes over (Sub-Task 3.5.6).
 *
 * <p>It is made from the log and from nothing else: no clock, no settings, nothing that is in
 * memory. So the same log always gives the same report.
 *
 * @param events in the order of their times
 * @param open flights at the end, the missing ones first
 */
public record ShiftReport(List<Event> events, List<OpenFlight> open) {

  /** What the service itself has written. */
  static final String SYSTEM = "system";

  /**
   * @param at when it was entered or noticed
   * @param callsign null if it is not about one flight, like the provenance
   */
  public record Event(
      Instant at, String callsign, DataProvenance provenance, String text, String by) {}

  /**
   * @param phase null if the flight is not missing
   * @param lastSeen null if the log has none, as for most flights of a running shift
   * @param search null if nobody has entered anything
   */
  public record OpenFlight(
      OffshoreFlight flight, Start phase, LastSeen lastSeen, SearchConditions search) {

    public String route() {
      return FlightStory.route(flight.plan());
    }

    public String onBoard() {
      return FlightStory.onBoard(flight.plan());
    }

    /** One fact in each line. */
    public List<String> facts(Instant now) {
      List<String> facts = new ArrayList<>();
      if (flight.status() == Status.PLANNED) {
        facts.add("Departure " + FlightStory.time(flight.plan().plannedDeparture(), now));
        return facts;
      }
      facts.add(
          "Last heard at "
              + FlightStory.time(flight.progress().lastReportAt(), now)
              + FlightStory.next(flight)
              + ", fuel until "
              + FlightStory.time(flight.fuelUntil(), now)
              + (flight.progress().onDeck() ? ", on deck" : "")
              + (flight.progress().radarService() ? ", under radar service" : ""));
      facts.add(FlightStory.seen(lastSeen, now));
      if (search != null) {
        facts.add("Search: " + FlightStory.search(search, now) + ", entered by " + search.enteredBy());
      }
      return facts;
    }
  }

  /**
   * @param from entries that were recorded later than this are the events
   */
  static ShiftReport of(Records records, Instant from) {
    Map<UUID, NavigableMap<Integer, OffshoreFlight>> flights = new LinkedHashMap<>();
    for (Logged<OffshoreFlight> each : records.flights()) {
      flights
          .computeIfAbsent(each.entry().id(), id -> new TreeMap<>())
          .put(each.entry().version(), each.entry());
    }
    List<Event> events = new ArrayList<>();
    for (Logged<OffshoreFlight> each : records.flights()) {
      if (each.recordedAt().isAfter(from)) {
        events.add(event(each.entry(), flights.get(each.entry().id()), records.phases()));
      }
    }
    for (Logged<LoggedPhase> each : records.phases()) {
      if (each.recordedAt().isAfter(from)) {
        PhaseStart start = each.entry().start();
        events.add(
            event(
                start.noticedAt(),
                flights.get(start.flightId()),
                FlightStory.phase(each.entry()),
                SYSTEM));
      }
    }
    for (Logged<PhaseAcknowledged> each : records.acknowledged()) {
      if (each.recordedAt().isAfter(from)) {
        PhaseAcknowledged entry = each.entry();
        events.add(
            event(
                entry.at(),
                flights.get(entry.flightId()),
                entry.phase() + " acknowledged",
                entry.by()));
      }
    }
    for (Logged<LoggedSearch> each : records.searches()) {
      if (each.recordedAt().isAfter(from)) {
        SearchConditions entered = each.entry().conditions();
        events.add(
            event(
                entered.enteredAt(),
                flights.get(each.entry().flightId()),
                "Search: " + FlightStory.search(entered, entered.enteredAt()),
                entered.enteredBy()));
      }
    }
    for (Logged<ShiftNote> each : records.notes()) {
      ShiftNote note = each.entry();
      events.add(
          event(
              note.writtenAt(),
              note.flightId() == null ? null : flights.get(note.flightId()),
              "Note: " + note.text(),
              note.writtenBy()));
    }
    // Stable: with the same time, a plan comes before the phase that follows from it.
    events.sort(Comparator.comparing(Event::at));
    return new ShiftReport(List.copyOf(events), open(flights, records));
  }

  private static Event event(
      OffshoreFlight flight,
      NavigableMap<Integer, OffshoreFlight> versions,
      List<Logged<LoggedPhase>> phases) {
    Map.Entry<Integer, OffshoreFlight> before = versions.lowerEntry(flight.version());
    String text = FlightStory.of(before == null ? null : before.getValue(), flight);
    LoggedPhase ended =
        before == null ? null : openPhase(before.getValue(), versions, phases, flight.changedAt());
    boolean over = ended != null && openPhase(flight, versions, phases, flight.changedAt()) == null;
    return event(
        flight.changedAt(),
        versions,
        over ? text + ". " + ended.start().start().phase() + " is over" : text,
        flight.changedBy());
  }

  private static Event event(
      Instant at, NavigableMap<Integer, OffshoreFlight> flight, String text, String by) {
    return flight == null
        ? new Event(at, null, null, text, by)
        : new Event(
            at,
            flight.lastEntry().getValue().plan().callsign().value(),
            flight.lastEntry().getValue().plan().provenance(),
            text,
            by);
  }

  /** The most serious phase that this version of the flight is in, by what was noticed until then. */
  private static LoggedPhase openPhase(
      OffshoreFlight flight,
      NavigableMap<Integer, OffshoreFlight> versions,
      List<Logged<LoggedPhase>> phases,
      Instant until) {
    return phases.stream()
        .map(Logged::entry)
        .filter(
            each ->
                each.start().flightId().equals(flight.id())
                    && each.start().version() <= flight.version()
                    && !each.start().noticedAt().isAfter(until))
        .filter(
            each ->
                !FlightStory.isOver(each.start(), versions.get(each.start().version()), flight))
        .max(Comparator.comparing(each -> each.start().start().phase()))
        .orElse(null);
  }

  private static List<OpenFlight> open(
      Map<UUID, NavigableMap<Integer, OffshoreFlight>> flights, Records records) {
    List<OpenFlight> open = new ArrayList<>();
    for (NavigableMap<Integer, OffshoreFlight> versions : flights.values()) {
      OffshoreFlight flight = versions.lastEntry().getValue();
      if (!flight.status().isOpen()) {
        continue;
      }
      LoggedPhase phase = openPhase(flight, versions, records.phases(), Instant.MAX);
      LastSeen seen = records.positions().get(flight.id());
      open.add(
          new OpenFlight(
              flight,
              phase == null ? null : phase.start().start(),
              seen == null && phase != null ? phase.lastSeen() : seen,
              newestSearch(records, flight.id())));
    }
    open.sort(
        Comparator.comparing(
                (OpenFlight each) -> each.phase() == null ? null : each.phase().phase(),
                Comparator.nullsFirst(Comparator.naturalOrder()))
            .reversed()
            .thenComparing(each -> each.flight().status() != Status.ACTIVE)
            .thenComparing(each -> each.flight().departure())
            .thenComparing(each -> each.flight().plan().callsign().value()));
    return List.copyOf(open);
  }

  private static SearchConditions newestSearch(Records records, UUID flightId) {
    return records.searches().stream()
        .map(Logged::entry)
        .filter(each -> each.flightId().equals(flightId))
        .map(LoggedSearch::conditions)
        .max(Comparator.comparing(SearchConditions::entry))
        .orElse(null);
  }

  /** True if the next operator must not take a flight of the simulator for a real one. */
  public boolean hasSimulated() {
    return Stream.concat(
            events.stream().map(Event::provenance),
            open.stream().map(each -> each.flight().plan().provenance()))
        .anyMatch(provenance -> provenance == DataProvenance.SIMULATED);
  }
}
