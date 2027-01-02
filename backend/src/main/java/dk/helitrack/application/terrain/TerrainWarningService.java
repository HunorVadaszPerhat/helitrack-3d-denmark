package dk.helitrack.application.terrain;

import dk.helitrack.application.alert.AlertLifecycleService;
import dk.helitrack.application.altimetry.RegionalAltimetryService;
import dk.helitrack.application.obstacle.ObstacleClearanceService;
import dk.helitrack.application.traffic.TrackStore;
import dk.helitrack.application.traffic.TrackedAircraft;
import dk.helitrack.domain.airpicture.FusedEstimate;
import dk.helitrack.domain.airpicture.SystemTrack;
import dk.helitrack.domain.alert.AlertCategory;
import dk.helitrack.domain.alert.AlertSeverity;
import dk.helitrack.domain.alert.AlertState;
import dk.helitrack.domain.alert.OperationalAlert;
import dk.helitrack.domain.altimetry.DanishGeoidService;
import dk.helitrack.domain.altimetry.StandardAtmosphereAltimetry;
import dk.helitrack.domain.model.AltitudeReference;
import dk.helitrack.domain.model.AltitudeUnit;
import dk.helitrack.domain.model.Callsign;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.GeometricAltitude;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.ReportQuality;
import dk.helitrack.domain.model.SpeedUnit;
import dk.helitrack.domain.obstacle.ClearanceMargins;
import dk.helitrack.domain.obstacle.WindTurbine;
import dk.helitrack.domain.release.ReleaseLabel;
import dk.helitrack.domain.surveillance.SurveillanceQuality;
import dk.helitrack.domain.terrain.Helideck;
import dk.helitrack.domain.terrain.PathAhead;
import dk.helitrack.domain.terrain.TerrainGrid;
import dk.helitrack.domain.terrain.TerrainRule;
import dk.helitrack.domain.terrain.TerrainRule.Kind;
import dk.helitrack.domain.terrain.TerrainRule.Level;
import dk.helitrack.domain.terrain.TerrainRule.Threat;
import dk.helitrack.domain.terrain.Wind;
import dk.helitrack.domain.weather.WeatherObservation;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.DoubleAdder;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Watches all aircraft for terrain and obstacles, and raises and clears the alerts (Sub-Task
 * 3.4.3). Advisory only: it runs on the ground, on data that is seconds old.
 *
 * <p>{@link TerrainRule} judges one moment. This class looks at several:
 *
 * <ul>
 *   <li>One bad report raises nothing. The danger has to be there in a second report, or for 3 s.
 *   <li>A warning replaces the caution for the same threat, and is an alert of its own. So it makes
 *       its own sound, has to be acknowledged again, and both times stay on record ({@code
 *       HT-TWS-01}).
 *   <li>An alert ends when the danger has been gone for 10 s. If the aircraft does not state the
 *       integrity of its position, an operator has to clear it (Sub-Task 3.2.2).
 *   <li>Missing data never ends an alert.
 * </ul>
 */
public final class TerrainWarningService {

  private static final Logger log = LoggerFactory.getLogger(TerrainWarningService.class);

  static final Duration CONFIRM_WITHIN = Duration.ofSeconds(3);
  static final Duration OVER_AFTER = Duration.ofSeconds(10);

  /** Time between two rounds beyond this was not watched. */
  static final Duration LONGEST_ROUND = Duration.ofSeconds(5);

  /** Room for what the path ahead adds to speed times time. */
  private static final double EXTRA_SEARCH_METRES = 5_000;

  private static final TerrainRule.Assessment ON_GROUND =
      new TerrainRule.Assessment(TerrainRule.Phase.HOVER, List.of(), true, true);

  /** Why an aircraft cannot be watched, or only in part. */
  public enum Gap {
    /** Ground of unknown height below or ahead. Known ground and obstacles are still checked. */
    NO_TERRAIN,
    /** The last position or height is too old. */
    TOO_OLD,
    /** No height above sea level: none reported, or no current air pressure to correct it with. */
    NO_HEIGHT,
    /** The aircraft does not report its climb or sink rate. */
    NO_VERTICAL_RATE,
    /** Over open sea without current wind. The sink rate is still checked, the airspeed is not. */
    NO_WIND
  }

  public record GapView(
      String icao24, String callsign, DataProvenance provenance, ReleaseLabel label, Gap gap) {}

  public enum WarningState {
    ACTIVE,
    /** The danger seems to be gone, but nobody has confirmed it. */
    ENDED,
    /** The aircraft can no longer be judged. */
    NO_DATA
  }

  /**
   * @param secondsLeft null unless the state is {@link WarningState#ACTIVE} and the danger was
   *     there in this round, and will come true if the aircraft goes on like this
   */
  public record Warning(
      String alertId,
      int systemTrackNumber,
      String icao24,
      String callsign,
      DataProvenance provenance,
      ReleaseLabel label,
      Kind kind,
      Level level,
      WarningState state,
      String reason,
      Double secondsLeft,
      Instant raisedAt,
      boolean acknowledged) {}

  /**
   * Result of one round, for one clearance: number and lists have only what is released to it.
   *
   * @param evaluatedAt null before the first round
   * @param obstaclesKnown false if the wind turbines could not be read
   * @param watched number of aircraft that are fully watched
   */
  public record Status(
      Instant evaluatedAt,
      boolean terrainLoaded,
      boolean obstaclesKnown,
      int watched,
      List<GapView> gaps,
      List<Warning> warnings) {}

  private final TrackStore trackStore;
  private final TerrainGrid terrain;
  private final List<Helideck> helidecks;
  private final RegionalAltimetryService altimetry;
  private final DanishGeoidService geoid;
  private final ObstacleClearanceService obstacles;
  private final AlertLifecycleService alerts;
  private final Clock clock;

  private final Map<ThreatKey, Watch> watches = new HashMap<>();
  private final Map<DataProvenance, DoubleAdder> secondsWatched = new ConcurrentHashMap<>();
  private final Map<AlertType, LongAdder> alertsRaised = new ConcurrentHashMap<>();
  private boolean obstaclesKnown;
  private volatile Map<ReleaseLabel, Status> statuses;

  public TerrainWarningService(
      TrackStore trackStore,
      TerrainGrid terrain,
      List<Helideck> helidecks,
      RegionalAltimetryService altimetry,
      DanishGeoidService geoid,
      ObstacleClearanceService obstacles,
      AlertLifecycleService alerts,
      Clock clock) {
    this.trackStore = Objects.requireNonNull(trackStore, "trackStore must not be null");
    this.terrain = Objects.requireNonNull(terrain, "terrain must not be null");
    this.helidecks = List.copyOf(helidecks);
    this.altimetry = Objects.requireNonNull(altimetry, "altimetry must not be null");
    this.geoid = Objects.requireNonNull(geoid, "geoid must not be null");
    this.obstacles = Objects.requireNonNull(obstacles, "obstacles must not be null");
    this.alerts = Objects.requireNonNull(alerts, "alerts must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.statuses =
        forEachClearance(
            clearance -> new Status(null, !terrain.isEmpty(), false, 0, List.of(), List.of()));
  }

  public Status status(ReleaseLabel clearance) {
    return statuses.get(clearance);
  }

  private static Map<ReleaseLabel, Status> forEachClearance(Function<ReleaseLabel, Status> status) {
    return Arrays.stream(ReleaseLabel.values())
        .collect(Collectors.toUnmodifiableMap(clearance -> clearance, status));
  }

  /** Flight time of fully watched aircraft since the start, in hours (Sub-Task 3.4.5). */
  public double hoursWatched(DataProvenance provenance) {
    DoubleAdder seconds = secondsWatched.get(provenance);
    return seconds == null ? 0 : seconds.sum() / 3_600;
  }

  /** Alerts raised since the start. Divided by the hours, this is the nuisance rate. */
  public long alertsRaised(DataProvenance provenance, Kind kind, Level level) {
    LongAdder count = alertsRaised.get(new AlertType(provenance, kind, level));
    return count == null ? 0 : count.sum();
  }

  /** Judges every aircraft once. Call this about once per second. */
  public synchronized void update() {
    Instant now = clock.instant();
    Instant last = status(ReleaseLabel.RESTRICTED).evaluatedAt();
    Duration sinceLast = last == null ? Duration.ZERO : Duration.between(last, now);
    double seconds = Math.min(sinceLast.toMillis(), LONGEST_ROUND.toMillis()) / 1e3;
    if (!obstaclesKnown) {
      loadObstacles();
    }
    watches.values().forEach(watch -> watch.state = WarningState.NO_DATA);

    Map<Integer, FusedEstimate> estimates =
        trackStore.systemTracks(ReleaseLabel.RESTRICTED).stream()
            .collect(Collectors.toMap(SystemTrack::number, SystemTrack::estimate));
    Map<Integer, List<TrackedAircraft>> aircraft =
        trackStore.findAll(ReleaseLabel.RESTRICTED).stream()
            .collect(Collectors.groupingBy(TrackedAircraft::systemTrackNumber));

    List<ReleaseLabel> watched = new ArrayList<>();
    List<GapView> gaps = new ArrayList<>();
    for (Map.Entry<Integer, List<TrackedAircraft>> entry : aircraft.entrySet()) {
      Subject subject = Subject.of(entry.getKey(), entry.getValue(), this::heightAboveSea);
      if (subject.newest.quality().onGround()) {
        watch(subject, ON_GROUND, now);
        continue;
      }
      Optional<Gap> gap = judge(subject, estimates.get(entry.getKey()), now);
      if (gap.isEmpty()) {
        watched.add(subject.label);
        secondsWatched
            .computeIfAbsent(subject.newest.source().provenance(), ignored -> new DoubleAdder())
            .add(seconds);
      } else {
        gaps.add(
            new GapView(
                subject.newest.icao24().hex(),
                subject.callsign,
                subject.newest.source().provenance(),
                subject.label,
                gap.get()));
      }
    }
    gaps.sort(Comparator.comparing(GapView::icao24));
    List<Warning> warnings = warnings();
    statuses =
        forEachClearance(
            clearance ->
                new Status(
                    now,
                    !terrain.isEmpty(),
                    obstaclesKnown,
                    (int) watched.stream().filter(each -> each.isReleasedTo(clearance)).count(),
                    gaps.stream().filter(each -> each.label.isReleasedTo(clearance)).toList(),
                    warnings.stream().filter(each -> each.label.isReleasedTo(clearance)).toList()));
  }

  private Optional<Gap> judge(Subject subject, FusedEstimate estimate, Instant now) {
    if (estimate == null || isTooOld(estimate.time(), now)) {
      return Optional.of(Gap.TOO_OLD);
    }
    if (subject.height == null) {
      return Optional.of(Gap.NO_HEIGHT);
    }
    if (subject.height.report().verticalRate() == null) {
      return Optional.of(Gap.NO_VERTICAL_RATE);
    }
    if (isTooOld(subject.height.report().timeOfApplicability(), now)) {
      return Optional.of(Gap.TOO_OLD);
    }
    TerrainRule.Assessment assessment =
        TerrainRule.assess(
            terrain,
            helidecks,
            new TerrainRule.Aircraft(
                estimate,
                subject.height.metres(),
                subject.height.report().verticalRate(),
                subject.height.report().timeOfApplicability(),
                windAround(subject.newest).orElse(null)),
            obstaclesNear(subject, estimate, now),
            now);
    watch(subject, assessment, now);
    if (!assessment.groundKnown()) {
      return Optional.of(Gap.NO_TERRAIN);
    }
    return assessment.airspeedKnown() ? Optional.empty() : Optional.of(Gap.NO_WIND);
  }

  /** Follows each kind of threat from one round to the next. */
  private void watch(Subject subject, TerrainRule.Assessment assessment, Instant now) {
    for (Kind kind : Kind.values()) {
      ThreatKey key = new ThreatKey(subject.trackNumber, kind);
      Threat threat =
          assessment.threats().stream()
              .filter(candidate -> candidate.kind() == kind)
              .findFirst()
              .orElse(null);
      if (threat != null) {
        danger(key, watches.computeIfAbsent(key, ignored -> new Watch()), subject, threat, now);
        continue;
      }
      // Finding nothing means nothing if we could not see everything.
      boolean couldSee =
          switch (kind) {
            case OBSTACLE -> obstaclesKnown;
            case AIRSPEED, LOW_HEIGHT -> assessment.airspeedKnown();
            case TERRAIN, SINK_RATE -> assessment.groundKnown();
          };
      if (watches.containsKey(key) && couldSee && noDanger(key, subject, now)) {
        watches.remove(key);
      }
    }
  }

  private void danger(ThreatKey key, Watch watch, Subject subject, Threat threat, Instant now) {
    OperationalAlert alert = watch.alert();
    watch.subject = subject;
    watch.threat = threat;
    watch.state = watch.isOver(now) ? WarningState.ENDED : WarningState.ACTIVE;
    Instant reportTime = subject.newest.timeOfApplicability();
    Level confirmed = null;
    for (Level level : Level.values()) {
      if (threat.level().compareTo(level) < 0) {
        watch.firstSigns.remove(level);
        continue;
      }
      FirstSign sign =
          watch.firstSigns.computeIfAbsent(level, ignored -> new FirstSign(now, reportTime));
      if (reportTime.isAfter(sign.reportTime)
          || !now.isBefore(sign.seenAt.plus(CONFIRM_WITHIN))) {
        confirmed = level;
      }
    }
    if (confirmed == null) {
      return;
    }
    boolean isNew =
        alert == null
            || alert.state() == AlertState.CLEARED // By hand, although the danger is still there.
            || watch.isOver(now)
            || confirmed.compareTo(watch.level) > 0;
    watch.quietSince = null;
    watch.state = WarningState.ACTIVE;
    if (isNew) {
      raise(key, watch, confirmed, now);
    }
  }

  private void raise(ThreatKey key, Watch watch, Level level, Instant now) {
    Threat threat = watch.threat;
    watch.clearAlert(now);
    OperationalAlert alert =
        alerts.raise(
            "TERRAIN-WARNING:" + key.trackNumber + ":" + key.kind + ":" + level,
            key.kind == Kind.OBSTACLE ? AlertCategory.OBSTACLE : AlertCategory.TERRAIN,
            level == Level.WARNING ? AlertSeverity.CRITICAL : AlertSeverity.CAUTION,
            threat.reason(),
            causingValues(watch.subject, threat),
            now);
    watch.alertId = alert.id();
    watch.level = level;
    alertsRaised
        .computeIfAbsent(
            new AlertType(watch.subject.newest.source().provenance(), key.kind, level),
            ignored -> new LongAdder())
        .increment();
    log.warn(
        "{} {} [{}] {} {}: {}",
        key.kind,
        level,
        watch.subject.newest.source().provenance(),
        watch.subject.name(),
        alert.id(),
        threat.reason());
  }

  /** Returns true if the watch has come to its end. */
  private boolean noDanger(ThreatKey key, Subject subject, Instant now) {
    Watch watch = watches.get(key);
    watch.firstSigns.clear();
    OperationalAlert alert = watch.alert();
    if (alert == null || alert.state() == AlertState.CLEARED) {
      return true;
    }
    watch.subject = subject;
    watch.threat = null;
    if (watch.quietSince == null) {
      watch.quietSince = now;
    }
    watch.state = watch.isOver(now) ? WarningState.ENDED : WarningState.ACTIVE;
    if (watch.state == WarningState.ACTIVE) {
      return false;
    }
    if (alert.state() == AlertState.SUPPRESSED) {
      return true;
    }
    ReportQuality quality = subject.newest.quality();
    if (!SurveillanceQuality.of(quality.nic(), quality.nacP(), quality.sil()).canClearAlert()) {
      return false;
    }
    watch.clearAlert(now);
    log.info("{} {} {} is over", key.kind, subject.name(), watch.alertId);
    return true;
  }

  private List<Warning> warnings() {
    List<Warning> warnings = new ArrayList<>();
    for (Iterator<Map.Entry<ThreatKey, Watch>> i = watches.entrySet().iterator(); i.hasNext(); ) {
      Map.Entry<ThreatKey, Watch> entry = i.next();
      Watch watch = entry.getValue();
      OperationalAlert alert = watch.alert();
      if (alert == null || !alert.isOpen()) {
        // Without data nobody will come back to it, so it ends here once it has been cleared.
        if (watch.state == WarningState.NO_DATA) {
          i.remove();
        }
        continue;
      }
      PositionReport report = watch.subject.newest;
      boolean now = watch.state == WarningState.ACTIVE && watch.threat != null;
      warnings.add(
          new Warning(
              alert.id(),
              entry.getKey().trackNumber,
              report.icao24().hex(),
              watch.subject.callsign,
              report.source().provenance(),
              watch.subject.label,
              entry.getKey().kind,
              watch.level,
              watch.state,
              alert.reason(),
              now ? watch.threat.secondsLeft() : null,
              alert.raisedAt(),
              alert.state() == AlertState.ACKNOWLEDGED));
    }
    warnings.sort(
        Comparator.comparing(Warning::level)
            .thenComparing(Warning::raisedAt)
            .reversed()
            .thenComparing(Warning::alertId));
    return List.copyOf(warnings);
  }

  private static Map<String, String> causingValues(Subject subject, Threat threat) {
    PositionReport report = subject.height.report();
    Map<String, String> values = new LinkedHashMap<>();
    values.put("icao24", report.icao24().hex());
    values.put("provenance", report.source().provenance().name());
    values.put("label", subject.label.name());
    if (threat.secondsLeft() != null) {
      values.put("secondsLeft", String.format(Locale.ROOT, "%.1f", threat.secondsLeft()));
    }
    values.put("heightMetres", String.format(Locale.ROOT, "%.1f", subject.height.metres()));
    values.put("heightFrom", subject.height.from());
    values.put(
        "verticalRateMps",
        String.format(Locale.ROOT, "%.1f", report.verticalRate().metresPerSecond()));
    values.put("latitude", String.format(Locale.ROOT, "%.5f", report.position().latitudeDegrees()));
    values.put(
        "longitude", String.format(Locale.ROOT, "%.5f", report.position().longitudeDegrees()));
    values.put("reportTime", report.timeOfApplicability().toString());
    return values;
  }

  private static boolean isTooOld(Instant time, Instant now) {
    return Duration.between(time, now).compareTo(TerrainRule.MAX_AGE) > 0;
  }

  /**
   * Height above sea level: pressure altitude, corrected with the local air pressure, or else the
   * height from satellites. Over open sea it is the other way round, because the next station may be
   * 200 km away. A pressure altitude without correction can be wrong by 250 m, so it is not used
   * ({@code HT-ALT-03}).
   */
  private Optional<Height> heightAboveSea(PositionReport report) {
    return TerrainRule.isOpenSea(
            report.position().latitudeDegrees(), report.position().longitudeDegrees())
        ? satelliteHeight(report).or(() -> pressureHeight(report))
        : pressureHeight(report).or(() -> satelliteHeight(report));
  }

  private Optional<Height> pressureHeight(PositionReport report) {
    if (report.pressureAltitude() == null) {
      return Optional.empty();
    }
    return weatherAround(report)
        .map(
            weather ->
                StandardAtmosphereAltimetry.toMslFeet(
                    report.pressureAltitude().inFeet(), weather.pressureHpa()))
        .map(feet -> new Height(report, AltitudeUnit.FEET.toMetres(feet), "PRESSURE_QNH"));
  }

  private Optional<Height> satelliteHeight(PositionReport report) {
    GeometricAltitude geometric = report.geometricAltitude();
    if (geometric == null || geometric.reference() == AltitudeReference.GROUND_LEVEL) {
      return Optional.empty();
    }
    double metres = geometric.inMetres();
    if (geometric.reference() == AltitudeReference.WGS84_ELLIPSOID) {
      metres =
          geoid
              .undulationAt(
                  report.position().latitudeDegrees(), report.position().longitudeDegrees())
              .ellipsoidToMslMetres(metres);
    }
    return Optional.of(new Height(report, metres, "SATELLITE"));
  }

  private Optional<Wind> windAround(PositionReport report) {
    return weatherAround(report)
        .filter(weather -> weather.windSpeedKnots() != null && weather.windDirectionDeg() != null)
        .map(
            weather ->
                new Wind(
                    weather.windDirectionDeg(),
                    SpeedUnit.KNOTS.toMetresPerSecond(weather.windSpeedKnots())));
  }

  /**
   * Weather that is not older than an hour. Without internet the backend invents weather. That says
   * nothing about real aircraft, and real weather says nothing about simulated ones.
   */
  private Optional<WeatherObservation> weatherAround(PositionReport report) {
    return altimetry
        .observationAt(report.position().latitudeDegrees(), report.position().longitudeDegrees())
        .filter(
            weather ->
                weather.simulated()
                    == (report.source().provenance() == DataProvenance.SIMULATED));
  }

  private void loadObstacles() {
    try {
      obstacles.refreshIndex();
      obstaclesKnown = true;
    } catch (RuntimeException ex) {
      log.warn("No obstacle warnings: the wind turbines cannot be read: {}", ex.getMessage());
    }
  }

  /** Turbines that the aircraft could reach, without those at which it has leave to hoist. */
  private List<TerrainRule.Obstacle> obstaclesNear(
      Subject subject, FusedEstimate estimate, Instant now) {
    if (!obstaclesKnown) {
      return List.of();
    }
    double reach = estimate.groundSpeedMps() * PathAhead.MAX_SECONDS + EXTRA_SEARCH_METRES;
    // With margins as wide as this, every turbine within reach is a hit, and we get them all.
    ClearanceMargins all =
        new ClearanceMargins(
            reach, 1e6, reach, ClearanceMargins.DEFAULT_MISSING_FOUNDATION_ALLOWANCE_METRES);
    double height = subject.height.metres();
    return obstacles
        .evaluateTrackForAircraft(
            subject.newest.icao24().hex(),
            estimate.latitudeDegrees(),
            estimate.longitudeDegrees(),
            height,
            now,
            all)
        .stream()
        .filter(result -> !result.mutedByHoistException())
        .map(
            result -> {
              WindTurbine turbine = result.clearance().obstacle().turbine();
              return new TerrainRule.Obstacle(
                  "Wind turbine of " + turbine.windFarmName() + " (" + turbine.gsrnId() + ")",
                  turbine.utm32EastingMetres(),
                  turbine.utm32NorthingMetres(),
                  result.clearance().obstacle().rotorRadiusMetres(),
                  height - result.clearance().verticalClearanceMetres());
            })
        .toList();
  }

  private record ThreatKey(int trackNumber, Kind kind) {}

  private record AlertType(DataProvenance provenance, Kind kind, Level level) {}

  /** When a danger of some level first appeared, and in which report. */
  private record FirstSign(Instant seenAt, Instant reportTime) {}

  /**
   * @param from which of the two kinds of altitude was used
   */
  private record Height(PositionReport report, double metres, String from) {}

  /**
   * One aircraft, as all its sensors see it.
   *
   * @param height from the newest report that has one, or null
   */
  private record Subject(
      int trackNumber,
      ReleaseLabel label,
      PositionReport newest,
      Height height,
      String callsign) {

    static Subject of(
        int trackNumber,
        List<TrackedAircraft> sources,
        Function<PositionReport, Optional<Height>> heightAboveSea) {
      List<PositionReport> newestFirst =
          sources.stream()
              .map(source -> source.trackState().latestReport())
              .sorted(Comparator.comparing(PositionReport::timeOfApplicability).reversed())
              .toList();
      return new Subject(
          trackNumber,
          sources.getFirst().label(),
          newestFirst.getFirst(),
          newestFirst.stream()
              .flatMap(report -> heightAboveSea.apply(report).stream())
              .findFirst()
              .orElse(null),
          newestFirst.stream()
              .flatMap(report -> report.optionalCallsign().stream())
              .findFirst()
              .map(Callsign::value)
              .orElse(null));
    }

    String name() {
      return callsign == null ? newest.icao24().hex() : callsign;
    }
  }

  /** What is remembered about one threat to one aircraft. */
  private final class Watch {
    private Subject subject;
    private Threat threat;
    private WarningState state = WarningState.ACTIVE;
    private final Map<Level, FirstSign> firstSigns = new HashMap<>();

    /** Level of the alert that was raised last, or null. */
    private Level level;

    private String alertId;
    private Instant quietSince;

    OperationalAlert alert() {
      return alertId == null ? null : alerts.findById(alertId).orElse(null);
    }

    void clearAlert(Instant now) {
      OperationalAlert alert = alert();
      if (alert != null && alert.isOpen()) {
        alerts.clear(alertId, now);
      }
    }

    boolean isOver(Instant now) {
      return quietSince != null && !now.isBefore(quietSince.plus(OVER_AFTER));
    }
  }
}
