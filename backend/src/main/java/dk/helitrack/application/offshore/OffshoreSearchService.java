package dk.helitrack.application.offshore;

import dk.helitrack.application.altimetry.RegionalAltimetryService;
import dk.helitrack.application.offshore.OffshoreAlertingService.FlightInPhase;
import dk.helitrack.application.traffic.ApiErrorCode;
import dk.helitrack.application.traffic.TrackStore;
import dk.helitrack.application.traffic.TrackedAircraft;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.TrackFreshness;
import dk.helitrack.domain.model.TrackState;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.offshore.FlightPlan;
import dk.helitrack.domain.offshore.LastPosition;
import dk.helitrack.domain.offshore.OffshoreFlight;
import dk.helitrack.domain.offshore.OffshoreFlight.Status;
import dk.helitrack.domain.offshore.Place;
import dk.helitrack.domain.offshore.Progress;
import dk.helitrack.domain.offshore.SearchConditions;
import dk.helitrack.domain.offshore.SearchConditions.Wind;
import dk.helitrack.domain.offshore.SearchObject;
import dk.helitrack.domain.offshore.SearchPattern;
import dk.helitrack.domain.offshore.SearchRules;
import dk.helitrack.domain.offshore.SearchRules.Circle;
import dk.helitrack.domain.offshore.SearchRules.Drift;
import dk.helitrack.domain.release.AircraftLabels;
import dk.helitrack.domain.release.ReleaseLabel;
import dk.helitrack.domain.weather.WeatherObservation;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Where to search for an aircraft in an alerting phase (Sub-Task 3.5.4).
 *
 * <p>The air picture forgets everything at a restart, so the last position of every active flight
 * goes to the database. As with the phases, {@link #observe()} needs no database, and {@link
 * #synchronize()} runs on another thread.
 */
public final class OffshoreSearchService {

  private static final Logger log = LoggerFactory.getLogger(OffshoreSearchService.class);

  /** The area now, and when a helicopter that leaves now may arrive. */
  static final List<Duration> AHEAD =
      List.of(Duration.ZERO, Duration.ofMinutes(10), Duration.ofMinutes(30), Duration.ofMinutes(60));

  /** A clock in the browser may be a little ahead. */
  private static final Duration CLOCK_TOLERANCE = Duration.ofMinutes(1);

  /**
   * @param trackedErrorNm how far from its last position in the air picture an aircraft may have
   *     reached the water
   * @param reportedErrorNm the same for a place that the crew has reported
   * @param helicopterKnots assumed speed, for how long a helicopter needs to the area
   * @param helicopterRange a helicopter that needs longer is not in range
   */
  public record Settings(
      double trackedErrorNm,
      double reportedErrorNm,
      double helicopterKnots,
      Duration helicopterRange) {

    public Settings {
      if (!(trackedErrorNm >= 0)
          || !(reportedErrorNm >= 0)
          || !(helicopterKnots > 0)
          || !helicopterRange.isPositive()) {
        throw new IllegalArgumentException("The settings for the search are out of range");
      }
    }
  }

  /**
   * The aircraft may have flown on after the last position, until the call that it has missed.
   *
   * @param towards the next place on the route
   */
  public record FlownOn(double nauticalMiles, String towards, Instant until) {}

  /**
   * @param station null if an operator has entered the wind
   */
  public record WindUsed(Wind wind, WeatherObservation station) {}

  /**
   * @param label of the track of this helicopter
   * @param nauticalMiles to the centre of the area now
   * @param flightTime at the assumed speed. Nobody knows its fuel or whether it can help
   */
  public record HelicopterInRange(
      String callsign,
      String icao24,
      ReleaseLabel label,
      double nauticalMiles,
      Duration flightTime,
      boolean onGround) {}

  /**
   * @param label of the last position, and so of everything that was calculated from it. Each
   *     helicopter has its own
   * @param flownOn null if the last position is not older than the missed call, or was entered
   * @param conditions null if nobody has entered anything
   * @param wind null if it is unknown; then there is no drift and no circle either
   * @param circles for now, and for the times of {@link #AHEAD}
   */
  public record SearchArea(
      FlightInPhase flight,
      ReleaseLabel label,
      LastPosition last,
      FlownOn flownOn,
      SearchObject object,
      SearchConditions conditions,
      WindUsed wind,
      Drift drift,
      List<Circle> circles,
      List<HelicopterInRange> helicopters) {}

  /** Everything in it is as of the same time. */
  public record Areas(Instant evaluatedAt, List<SearchArea> areas) {}

  /**
   * @param area what it was calculated from
   * @param circle the part of the area that is searched
   * @param flightTime at the search speed, without turns
   * @param onScene with the usual allowance for turns and for a closer look at something
   * @param driftMeanwhileNm how far the search object moves during the flight time
   */
  public record PlannedPattern(
      SearchArea area,
      Circle circle,
      SearchPattern pattern,
      double knots,
      Duration flightTime,
      Duration onScene,
      double driftMeanwhileNm) {}

  /** US National SAR Supplement, "search endurance": 85 % of the time on scene is searching. */
  private static final double SEARCHING_SHARE = 0.85;

  private static final double MAX_SEARCH_KNOTS = 200;

  private final OffshoreAlertingService alerting;
  private final OffshoreFlightLog flights;
  private final SearchLog searches;
  private final TrackStore tracks;
  private final AircraftLabels labels;
  private final RegionalAltimetryService weather;
  private final SearchRules rules;
  private final Settings settings;
  private final Clock clock;

  /**
   * For each clearance, the newest position of the aircraft that are released to it. A restricted one
   * must not even replace an older open one (Sub-Task 3.6.3). The database has those of the highest
   * clearance.
   */
  private final Map<ReleaseLabel, Map<UUID, SeenPosition>> seen =
      Map.copyOf(
          Arrays.stream(ReleaseLabel.values())
              .collect(Collectors.toMap(each -> each, each -> new ConcurrentHashMap<>())));

  private final Map<UUID, SearchConditions> conditions = new ConcurrentHashMap<>();

  /** What the database has of each flight that was read from it. Only for {@link #synchronize()}. */
  private final Map<UUID, Instant> stored = new ConcurrentHashMap<>();

  public OffshoreSearchService(
      OffshoreAlertingService alerting,
      OffshoreFlightLog flights,
      SearchLog searches,
      TrackStore tracks,
      AircraftLabels labels,
      RegionalAltimetryService weather,
      SearchRules rules,
      Settings settings,
      Clock clock) {
    this.alerting = Objects.requireNonNull(alerting, "alerting must not be null");
    this.flights = Objects.requireNonNull(flights, "flights must not be null");
    this.searches = Objects.requireNonNull(searches, "searches must not be null");
    this.tracks = Objects.requireNonNull(tracks, "tracks must not be null");
    this.labels = Objects.requireNonNull(labels, "labels must not be null");
    this.weather = Objects.requireNonNull(weather, "weather must not be null");
    this.rules = Objects.requireNonNull(rules, "rules must not be null");
    this.settings = Objects.requireNonNull(settings, "settings must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  /** Remembers where the active flights are, about once per second. */
  public void observe() {
    Instant now = clock.instant();
    for (OffshoreFlight flight : alerting.activeFlights()) {
      seen.forEach(
          (clearance, positions) ->
              FlightTracks.lastSeen(tracks, clearance, flight, now)
                  .ifPresent(report -> remember(positions, flight.id(), seen(report))));
    }
  }

  /**
   * Stores the last positions, and after a restart reads them back.
   *
   * @throws RuntimeException if the database does not answer; everything is tried again next time
   */
  public void synchronize() {
    Set<UUID> active =
        alerting.activeFlights().stream().map(OffshoreFlight::id).collect(Collectors.toSet());
    for (UUID id : active) {
      if (!stored.containsKey(id)) {
        Optional<SeenPosition> before = searches.findSeen(id);
        before.ifPresent(
            position ->
                seen.forEach(
                    (clearance, positions) -> {
                      if (label(position).isReleasedTo(clearance)) {
                        remember(positions, id, position);
                      }
                    }));
        searches.findNewestConditions(id).ifPresent(entry -> remember(id, entry));
        stored.put(id, before.map(SeenPosition::at).orElse(Instant.MIN));
      }
      SeenPosition newest = seen.get(ReleaseLabel.RESTRICTED).get(id);
      if (newest != null && newest.at().isAfter(stored.get(id))) {
        searches.saveSeen(id, newest);
        stored.put(id, newest.at());
      }
    }
    seen.values().forEach(positions -> positions.keySet().retainAll(active));
    for (Map<UUID, ?> each : List.of(conditions, stored)) {
      each.keySet().retainAll(active);
    }
  }

  /**
   * One area for each flight in an alerting phase, in the order of the alarms.
   *
   * @param clearance of the person who asks. What is above it counts for nothing here, so two people
   *     can get different areas for the same flight
   */
  public Areas areas(ReleaseLabel clearance) {
    Instant now = clock.instant();
    return new Areas(
        now,
        alerting.status().inPhase().stream().map(flight -> area(flight, clearance, now)).toList());
  }

  /**
   * A way to fly over the area of a missing flight (Sub-Task 3.5.5). Nothing is stored.
   *
   * @param ahead one of {@link #AHEAD}: when the helicopter will be there
   * @param trackSpacingNm what the crew can see to both sides, decided by people
   */
  public PlannedPattern pattern(
      ReleaseLabel clearance,
      UUID flightId,
      SearchPattern.Kind kind,
      Duration ahead,
      double trackSpacingNm,
      double knots) {
    SearchArea area =
        areas(clearance).areas().stream()
            .filter(each -> each.flight().flight().id().equals(flightId))
            .findFirst()
            .orElseThrow(
                () ->
                    new OffshoreFlightException(
                        ApiErrorCode.HT_FLIGHT_STEP_REFUSED,
                        "There is no search area. The flight is not missing",
                        null));
    if (area.circles().isEmpty()) {
      throw new OffshoreFlightException(
          ApiErrorCode.HT_FLIGHT_STEP_REFUSED,
          "There is no search area, because the wind is unknown. Enter it first",
          null);
    }
    int index = AHEAD.indexOf(ahead);
    try {
      if (index < 0) {
        throw new IllegalArgumentException("There is no search area for this time");
      }
      if (!(knots >= 1) || !(knots <= MAX_SEARCH_KNOTS)) {
        throw new IllegalArgumentException("The search speed must be between 1 and 200 kt");
      }
      Circle circle = area.circles().get(index);
      SearchPattern pattern =
          SearchPattern.of(
              kind, circle, Math.round(area.drift().towardsDegrees()) % 360, trackSpacingNm);
      Duration flightTime = pattern.flightTime(knots);
      return new PlannedPattern(
          area,
          circle,
          pattern,
          knots,
          flightTime,
          Duration.ofMillis(Math.round(flightTime.toMillis() / SEARCHING_SHARE)),
          area.drift().knots() * flightTime.toMillis() / 3_600_000.0);
    } catch (IllegalArgumentException ex) {
      throw new OffshoreFlightException(
          ApiErrorCode.HT_INVALID_FLIGHT_PLAN, ex.getMessage(), ex);
    }
  }

  /**
   * Records what an operator knows better than the system. It counts from the next question on.
   *
   * @param entered its entry number must be the one after the newest, so that an old screen cannot
   *     undo what a colleague has entered
   */
  public void enter(UUID flightId, SearchConditions entered) {
    OffshoreFlight flight =
        database(() -> flights.findNewest(flightId))
            .orElseThrow(
                () ->
                    new OffshoreFlightException(
                        ApiErrorCode.HT_FLIGHT_NOT_FOUND, "There is no such flight", null));
    String name = flight.plan().callsign().value();
    if (flight.status() != Status.ACTIVE) {
      throw new OffshoreFlightException(
          ApiErrorCode.HT_FLIGHT_STEP_REFUSED, name + " is " + flight.status(), null);
    }
    SearchConditions before =
        database(() -> searches.findNewestConditions(flightId)).orElse(null);
    if (entered.entry() != (before == null ? 1 : before.entry() + 1)) {
      throw changedByOther(name);
    }
    boolean newPosition =
        entered.position() != null
            && (before == null || !entered.position().equals(before.position()));
    if (newPosition) {
      checkTime(flight, entered.position().at());
    }
    if (!database(() -> searches.append(flightId, entered))) {
      throw changedByOther(name);
    }
    remember(flightId, entered);
    log.info(
        "Search for {} [{}]: entry {} by {}",
        name,
        flight.plan().provenance(),
        entered.entry(),
        entered.enteredBy().replaceAll("\\p{Cntrl}", " "));
  }

  /** The newest position counts. An older one would be stored and then ignored without a word. */
  private void checkTime(OffshoreFlight flight, Instant at) {
    if (at.isAfter(clock.instant().plus(CLOCK_TOLERANCE))) {
      throw new OffshoreFlightException(
          ApiErrorCode.HT_INVALID_FLIGHT_PLAN,
          "The time of the position is in the future. Times are in UTC",
          null);
    }
    SeenPosition track = seen.get(ReleaseLabel.RESTRICTED).get(flight.id());
    LastPosition known = lastPosition(flight, null, track);
    if (at.isBefore(known.at())) {
      throw new OffshoreFlightException(
          ApiErrorCode.HT_INVALID_FLIGHT_PLAN,
          "There is a newer position from " + known.at().truncatedTo(ChronoUnit.SECONDS),
          null);
    }
  }

  private SearchArea area(FlightInPhase missing, ReleaseLabel clearance, Instant now) {
    OffshoreFlight flight = missing.flight();
    SearchConditions entered = conditions.get(flight.id());
    SearchObject object = entered == null ? SearchObject.LIFE_RAFT : entered.object();
    SeenPosition track = seen.get(clearance).get(flight.id());
    LastPosition last = lastPosition(flight, entered, track);
    WindUsed wind =
        entered != null && entered.wind() != null
            ? new WindUsed(entered.wind(), null)
            : stationWind(last.position(), flight.plan().provenance()).orElse(null);
    Drift drift =
        wind == null
            ? null
            : rules.drift(object, wind.wind(), entered == null ? null : entered.current());
    List<Circle> circles =
        drift == null
            ? List.of()
            : AHEAD.stream().map(ahead -> rules.circle(last, drift, now.plus(ahead))).toList();
    Wgs84Position centre = circles.isEmpty() ? last.position() : circles.getFirst().centre();
    return new SearchArea(
        missing,
        last.source() == LastPosition.Source.TRACK ? label(track) : ReleaseLabel.OPEN,
        last,
        flownOn(missing, last),
        object,
        entered,
        wind,
        drift,
        circles,
        helicopters(flight, centre, track, clearance, now));
  }

  /** The newest of what the air picture, the crew and the operator have said. */
  private LastPosition lastPosition(
      OffshoreFlight flight, SearchConditions entered, SeenPosition track) {
    Progress progress = flight.progress();
    Place place = flight.place(progress.reached());
    LastPosition reported =
        new LastPosition(
            LastPosition.Source.REPORT,
            place.position(),
            progress.onDeck() ? progress.lastReportAt() : progress.legStart(),
            place.name(),
            null,
            settings.reportedErrorNm());
    LastPosition tracked =
        track == null
            ? null
            : new LastPosition(
                LastPosition.Source.TRACK,
                track.position(),
                track.at(),
                null,
                track.groundSpeedKnots(),
                settings.trackedErrorNm());
    LastPosition typed =
        entered == null || entered.position() == null
            ? null
            : new LastPosition(
                LastPosition.Source.ENTERED,
                entered.position().position(),
                entered.position().at(),
                null,
                null,
                entered.position().errorNm());
    // At the same time, the first one counts: a track is more exact than a report.
    return Stream.of(typed, tracked, reported)
        .filter(Objects::nonNull)
        .max(Comparator.comparing(LastPosition::at))
        .orElseThrow();
  }

  private FlownOn flownOn(FlightInPhase missing, LastPosition last) {
    if (last.source() == LastPosition.Source.ENTERED) {
      return null;
    }
    OffshoreFlight flight = missing.flight();
    Instant noContact = flight.progress().noContactSince();
    Instant until =
        noContact != null && noContact.isBefore(missing.call().at())
            ? noContact
            : missing.call().at();
    if (!until.isAfter(last.at())) {
      return null;
    }
    double knots =
        last.groundSpeedKnots() != null && last.groundSpeedKnots() > 0
            ? last.groundSpeedKnots()
            : flight.plan().cruiseKnots() != null
                ? flight.plan().cruiseKnots()
                : settings.helicopterKnots();
    return new FlownOn(
        knots * Duration.between(last.at(), until).toSeconds() / 3_600,
        flight.place(flight.progress().reached() + 1).name(),
        until);
  }

  /** Invented weather is for simulated flights only, and real weather for real ones. */
  private Optional<WindUsed> stationWind(Wgs84Position position, DataProvenance provenance) {
    return weather
        .observationAt(position.latitudeDegrees(), position.longitudeDegrees())
        .filter(station -> station.simulated() == (provenance == DataProvenance.SIMULATED))
        .filter(station -> station.windSpeedKnots() != null && station.windDirectionDeg() != null)
        .map(
            station ->
                new WindUsed(
                    new Wind(
                        station.windDirectionDeg(),
                        Math.min(station.windSpeedKnots(), Wind.MAX_KNOTS)),
                    station));
  }

  private List<HelicopterInRange> helicopters(
      OffshoreFlight missing,
      Wgs84Position centre,
      SeenPosition itself,
      ReleaseLabel clearance,
      Instant now) {
    Map<Integer, TrackedAircraft> newest =
        tracks.findAll(clearance).stream()
            .filter(
                each -> each.classification() != null && each.classification().isHelicopter())
            .filter(
                each ->
                    each.trackState().source().provenance() == missing.plan().provenance()
                        && each.trackState().freshnessAt(now) == TrackFreshness.FRESH)
            .filter(
                each ->
                    !missing.plan().callsign().equals(each.trackState().lastKnownCallsign())
                        && (itself == null
                            || !each.trackState().icao24().hex().equals(itself.icao24())))
            .collect(
                Collectors.toMap(
                    TrackedAircraft::systemTrackNumber,
                    each -> each,
                    (one, other) ->
                        one.trackState()
                                .lastPositionTime()
                                .isBefore(other.trackState().lastPositionTime())
                            ? other
                            : one));
    return newest.values().stream()
        .map(each -> inRange(each.trackState(), each.label(), centre))
        .filter(each -> each.flightTime().compareTo(settings.helicopterRange()) <= 0)
        .sorted(Comparator.comparing(HelicopterInRange::nauticalMiles))
        .toList();
  }

  private HelicopterInRange inRange(TrackState track, ReleaseLabel label, Wgs84Position centre) {
    PositionReport report = track.latestReport();
    double miles = FlightPlan.nauticalMiles(report.position(), centre);
    return new HelicopterInRange(
        track.lastKnownCallsign() == null ? null : track.lastKnownCallsign().value(),
        track.icao24().hex(),
        label,
        miles,
        Duration.ofSeconds(Math.round(miles / settings.helicopterKnots() * 3_600)),
        report.quality() != null && report.quality().onGround());
  }

  private static void remember(
      Map<UUID, SeenPosition> positions, UUID flightId, SeenPosition position) {
    positions.merge(
        flightId, position, (old, other) -> other.at().isAfter(old.at()) ? other : old);
  }

  private ReleaseLabel label(SeenPosition position) {
    return labels.of(Icao24.of(position.icao24()));
  }

  private void remember(UUID flightId, SearchConditions entry) {
    conditions.merge(
        flightId, entry, (old, other) -> other.entry() > old.entry() ? other : old);
  }

  private static SeenPosition seen(PositionReport report) {
    return new SeenPosition(
        report.position(),
        // PostgreSQL stores microseconds.
        report.timeOfApplicability().truncatedTo(ChronoUnit.MICROS),
        report.icao24().hex(),
        report.groundSpeed() == null
            ? null
            : report.groundSpeed().inKnots());
  }

  private static <T> T database(Supplier<T> query) {
    try {
      return query.get();
    } catch (RuntimeException ex) {
      throw new OffshoreFlightException(
          ApiErrorCode.HT_FLIGHT_LOG_UNAVAILABLE,
          "The change could not be recorded, so it was not made",
          ex);
    }
  }

  private static OffshoreFlightException changedByOther(String callsign) {
    return new OffshoreFlightException(
        ApiErrorCode.HT_FLIGHT_CHANGED,
        "The search for "
            + callsign
            + " was changed by somebody else in the meantime. Look at it again",
        null);
  }
}
