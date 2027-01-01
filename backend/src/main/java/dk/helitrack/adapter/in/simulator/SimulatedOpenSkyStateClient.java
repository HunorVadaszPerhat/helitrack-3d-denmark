package dk.helitrack.adapter.in.simulator;

import dk.helitrack.adapter.in.opensky.GeoBoundingBox;
import dk.helitrack.adapter.in.opensky.OpenSkyPollResult;
import dk.helitrack.adapter.in.opensky.OpenSkyStateClient;
import dk.helitrack.adapter.in.opensky.OpenSkyStateObservation;
import dk.helitrack.adapter.in.opensky.OpenSkyStateVectorMapper;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.ReportQuality;
import dk.helitrack.domain.model.Wgs84Position;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * Local stand-in for OpenSky Network: runs the Danish scenarios, degrades them through the {@link
 * SensorModel}, and answers with exactly the same {@link OpenSkyPollResult} contract as the live
 * client (Sub-Task 1.4.3, HT-SIM-02).
 *
 * <p>The simulated state is rendered into OpenSky's positional {@code /states/all} arrays and sent
 * through the very same {@link OpenSkyStateVectorMapper} the live client uses. Validation,
 * rejection counting, emergency squawk detection and unit handling are therefore shared code, and
 * only the {@code SIMULATED} provenance of the {@link
 * dk.helitrack.domain.model.SurveillanceSource} differs. Consumers such as the credit-budget
 * scheduler and the feed-health monitor cannot tell which implementation they are talking to.
 *
 * <p>One thing goes beyond OpenSky: a scenario with {@link ScenarioInterference} also reports
 * position integrity, as an own receiver would. Without it there would be nothing to drop (Sub-Task
 * 3.3.4).
 *
 * <p>Simulated time follows the injected {@link Clock} in whole-second steps. The simulation keeps
 * a short history so each report can show the aircraft as it was one reporting delay ago.
 */
public final class SimulatedOpenSkyStateClient implements OpenSkyStateClient {

  /** Fixed simulation step; every sub-step respects the kinematics engine's 2 s ceiling. */
  public static final Duration STEP = Duration.ofSeconds(1);

  /** Longest report age that history must be able to serve. */
  private static final Duration HISTORY_WINDOW = Duration.ofSeconds(60);

  private static final int EMITTER_CATEGORY_ROTORCRAFT = 8;
  private static final int POSITION_SOURCE_ADSB = 0;
  private static final String ORIGIN_COUNTRY = "Denmark";

  private final List<ScenarioSimulationRunner> runners;

  /** Interference for each flight, in the order of the frames; null for a clean scenario. */
  private final List<ScenarioInterference> interferenceByFlight = new ArrayList<>();

  private final Instant start;
  private final SensorModel sensorModel;
  private final OpenSkyStateVectorMapper mapper;
  private final HelicopterAttitudeSynthesizer attitudeSynthesizer;
  private final Clock clock;
  private final GeoBoundingBox defaultBoundingBox;
  private final Deque<Frame> history = new ArrayDeque<>();

  private Instant simulatedUntil;

  public SimulatedOpenSkyStateClient(
      List<ScenarioDefinition> scenarios,
      SensorModel sensorModel,
      OpenSkyStateVectorMapper mapper,
      Clock clock,
      GeoBoundingBox defaultBoundingBox) {
    Objects.requireNonNull(scenarios, "scenarios must not be null");
    if (scenarios.isEmpty()) {
      throw new IllegalArgumentException("at least one scenario is required");
    }
    this.sensorModel = Objects.requireNonNull(sensorModel, "sensorModel must not be null");
    this.mapper = Objects.requireNonNull(mapper, "mapper must not be null");
    this.attitudeSynthesizer =
        new HelicopterAttitudeSynthesizer(SimulatorTrafficConfiguration.SIMULATED_SOURCE_ID);
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.defaultBoundingBox =
        Objects.requireNonNull(defaultBoundingBox, "defaultBoundingBox must not be null");

    // Start on a whole second so every poll lands on a predictable simulation grid.
    this.start = Instant.ofEpochSecond(clock.instant().getEpochSecond());
    HelicopterKinematicsEngine engine = new HelicopterKinematicsEngine();
    List<ScenarioSimulationRunner> created = new ArrayList<>(scenarios.size());
    for (ScenarioDefinition scenario : scenarios) {
      created.add(new ScenarioSimulationRunner(scenario, engine, start));
      interferenceByFlight.addAll(
          Collections.nCopies(scenario.flights().size(), scenario.interference()));
    }
    this.runners = List.copyOf(created);
    this.simulatedUntil = start;
  }

  @Override
  public synchronized OpenSkyPollResult fetchStates() {
    return fetchStates(defaultBoundingBox);
  }

  @Override
  public synchronized OpenSkyPollResult fetchStates(GeoBoundingBox boundingBox) {
    Objects.requireNonNull(boundingBox, "boundingBox must not be null");
    Instant now = clock.instant();
    advanceTo(now);

    List<List<Object>> rows = new ArrayList<>();
    Map<Icao24, ReportQuality> qualities = new HashMap<>();
    Frame latest = history.peekLast();
    if (latest != null) {
      for (int index = 0; index < latest.flights().size(); index++) {
        buildRow(index, now, boundingBox, qualities).ifPresent(rows::add);
      }
    }
    return withQuality(
        mapper.mapEnvelope(now.getEpochSecond(), rows, now, OptionalInt.empty()), qualities);
  }

  /** OpenSky rows have no column for integrity, so it is added to the finished reports. */
  private static OpenSkyPollResult withQuality(
      OpenSkyPollResult result, Map<Icao24, ReportQuality> qualities) {
    if (qualities.isEmpty()) {
      return result;
    }
    return new OpenSkyPollResult(
        result.snapshotTime(),
        result.receivedAt(),
        result.observations().stream()
            .map(observation -> withQuality(observation, qualities))
            .toList(),
        result.batchRejections(),
        result.rateLimitRemaining());
  }

  private static OpenSkyStateObservation withQuality(
      OpenSkyStateObservation observation, Map<Icao24, ReportQuality> qualities) {
    PositionReport r = observation.report();
    ReportQuality quality = qualities.get(r.icao24());
    if (quality == null || r.quality().onGround()) {
      return observation;
    }
    return new OpenSkyStateObservation(
        new PositionReport(
            r.icao24(),
            r.timeOfApplicability(),
            r.timeOfReceipt(),
            r.source(),
            r.position(),
            r.pressureAltitude(),
            r.geometricAltitude(),
            r.callsign(),
            r.squawk(),
            r.groundSpeed(),
            r.trueTrack(),
            r.verticalRate(),
            quality),
        observation.originCountry(),
        observation.verticalRateMetersPerSecond(),
        observation.specialPurposeIndicator(),
        observation.positionSource(),
        observation.emitterCategory());
  }

  /**
   * Returns synthesized attitude and rotor-speed samples for all departed flights at the current
   * simulation instant, unconditionally marked {@code SIMULATED} (Sub-Task 1.4.5, HT-SIM-02).
   */
  public synchronized List<dk.helitrack.domain.model.AttitudeSample> fetchAttitudeSamples() {
    Instant now = clock.instant();
    advanceTo(now);

    Frame latest = history.peekLast();
    if (latest == null) {
      return List.of();
    }
    List<dk.helitrack.domain.model.AttitudeSample> samples = new ArrayList<>();
    for (ScenarioSimulationRunner.SimulatedFlightSample flight : latest.flights()) {
      if (!flight.departed()) {
        continue;
      }
      samples.add(
          attitudeSynthesizer.synthesize(flight.flightPlan().icao24(), flight.state(), now));
    }
    return List.copyOf(samples);
  }

  /** Steps all scenarios in lockstep up to {@code now} and records one history frame per step. */
  private void advanceTo(Instant now) {
    while (!simulatedUntil.plus(STEP).isAfter(now)) {
      List<ScenarioSimulationRunner.SimulatedFlightSample> frameFlights = new ArrayList<>();
      for (ScenarioSimulationRunner runner : runners) {
        frameFlights.addAll(runner.step(STEP).flights());
      }
      simulatedUntil = simulatedUntil.plus(STEP);
      history.addLast(new Frame(simulatedUntil, List.copyOf(frameFlights)));
    }
    Instant oldestKept = now.minus(HISTORY_WINDOW);
    while (history.size() > 1 && history.peekFirst().time().isBefore(oldestKept)) {
      history.removeFirst();
    }
  }

  private Optional<List<Object>> buildRow(
      int flightIndex, Instant now, GeoBoundingBox box, Map<Icao24, ReportQuality> qualities) {
    Instant lookAt = now.minus(sensorModel.drawLatency());
    ScenarioSimulationRunner.SimulatedFlightSample sample = sampleAt(flightIndex, lookAt);
    if (!sample.departed()) {
      // A parked helicopter with its transponder off sends nothing.
      return Optional.empty();
    }
    ScenarioFlightPlan plan = sample.flightPlan();
    Optional<SensorMeasurement> measurement =
        sensorModel.sense(plan.icao24(), sample.state(), now);
    if (measurement.isEmpty()) {
      return Optional.empty();
    }

    SensorMeasurement m = measurement.get();
    Wgs84Position position = m.position();
    ScenarioInterference interference = interferenceByFlight.get(flightIndex);
    if (interference != null) {
      double seconds = Duration.between(start, m.measuredAt()).toMillis() / 1000.0;
      boolean affected = interference.affects(sample.state().position(), seconds);
      boolean spoofed = affected && interference.spoofs(plan.icao24());
      if (spoofed) {
        position = interference.displace(position);
      }
      qualities.put(
          plan.icao24(),
          affected && !spoofed
              ? ScenarioInterference.JAMMED_QUALITY
              : ScenarioInterference.GOOD_QUALITY);
    }
    double latitude = position.latitudeDegrees();
    double longitude = position.longitudeDegrees();
    if (latitude < box.minLatitude()
        || latitude > box.maxLatitude()
        || longitude < box.minLongitude()
        || longitude > box.maxLongitude()) {
      return Optional.empty();
    }

    long measuredEpoch = m.measuredAt().getEpochSecond();
    List<Object> row = new ArrayList<>(18);
    row.add(plan.icao24().hex().toLowerCase());
    row.add(String.format("%-8s", plan.callsign().value()));
    row.add(ORIGIN_COUNTRY);
    row.add(measuredEpoch);
    row.add(measuredEpoch);
    row.add(longitude);
    row.add(latitude);
    row.add(m.baroAltitudeMetres());
    row.add(m.onGround());
    row.add(m.groundSpeedMetresPerSecond());
    row.add(m.trueTrackDegrees());
    row.add(m.verticalRateMetresPerSecond());
    row.add(null);
    row.add(m.geometricAltitudeMetres());
    row.add(plan.squawk() != null ? plan.squawk().code() : null);
    row.add(false);
    row.add(POSITION_SOURCE_ADSB);
    row.add(EMITTER_CATEGORY_ROTORCRAFT);
    return Optional.of(row);
  }

  /** Newest history sample not later than {@code at}; the oldest one if history is too short. */
  private ScenarioSimulationRunner.SimulatedFlightSample sampleAt(int flightIndex, Instant at) {
    Frame chosen = history.peekFirst();
    for (Frame frame : history) {
      if (frame.time().isAfter(at)) {
        break;
      }
      chosen = frame;
    }
    return chosen.flights().get(flightIndex);
  }

  /** Number of simulated flights across all running scenarios. */
  public synchronized int flightCount() {
    Frame latest = history.peekLast();
    return latest == null ? 0 : latest.flights().size();
  }

  private record Frame(
      Instant time, List<ScenarioSimulationRunner.SimulatedFlightSample> flights) {}
}
