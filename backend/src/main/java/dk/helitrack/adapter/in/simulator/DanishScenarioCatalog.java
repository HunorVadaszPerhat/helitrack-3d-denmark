package dk.helitrack.adapter.in.simulator;

import dk.helitrack.domain.model.Callsign;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.Squawk;
import dk.helitrack.domain.model.Wgs84Position;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import tools.jackson.databind.json.JsonMapper;

/**
 * Loads the five built-in Danish helicopter simulation scenarios packaged from {@code
 * simulator/scenarios/*.json} (Sub-Task 1.4.2, HT-SIM-03).
 */
public final class DanishScenarioCatalog {

  public static final String SCENARIO_ROSKILDE_CIRCUITS = "roskilde-circuits";
  public static final String SCENARIO_AIR_AMBULANCE_CALL = "air-ambulance-call";
  public static final String SCENARIO_ESBJERG_TYRA_SHUTTLE = "esbjerg-tyra-shuttle";
  public static final String SCENARIO_HORNS_REV_HOIST = "horns-rev-hoist";
  public static final String SCENARIO_RESCUE_LAUNCH = "rescue-launch";

  /**
   * Scenario S5. Not one of the built-in five, so that the default picture stays free of
   * interference; select it with {@code helitrack.simulator.scenarios} (Sub-Task 3.3.4).
   */
  public static final String SCENARIO_BORNHOLM_INTERFERENCE = "bornholm-interference";

  /**
   * Shows the terrain warnings (Sub-Task 3.4.3). Not one of the built-in five either, because it is
   * meant to raise alerts. It needs the terrain around Ejer Bavnehøj.
   */
  public static final String SCENARIO_HIGH_GROUND_DESCENT = "high-ground-descent";

  /**
   * Two approaches to an invented platform, a normal one and one that loses its airspeed (Sub-Task
   * 3.4.4). Not one of the built-in five, because it is meant to raise alerts.
   */
  public static final String SCENARIO_PLATFORM_APPROACHES = "platform-approaches";

  public static final List<String> BUILT_IN_SCENARIO_IDS =
      List.of(
          SCENARIO_ROSKILDE_CIRCUITS,
          SCENARIO_AIR_AMBULANCE_CALL,
          SCENARIO_ESBJERG_TYRA_SHUTTLE,
          SCENARIO_HORNS_REV_HOIST,
          SCENARIO_RESCUE_LAUNCH);

  private static final String CLASSPATH_PREFIX = "/simulator/scenarios/";
  private static final JsonMapper JSON_MAPPER = JsonMapper.shared();

  private DanishScenarioCatalog() {}

  /** Loads all five built-in Danish scenarios in deterministic catalog order. */
  public static List<ScenarioDefinition> loadAll() throws IOException {
    List<ScenarioDefinition> definitions = new ArrayList<>(BUILT_IN_SCENARIO_IDS.size());
    for (String id : BUILT_IN_SCENARIO_IDS) {
      definitions.add(loadById(id));
    }
    return List.copyOf(definitions);
  }

  /** Loads a built-in scenario by its canonical ID (for example {@code "horns-rev-hoist"}). */
  public static ScenarioDefinition loadById(String scenarioId) throws IOException {
    Objects.requireNonNull(scenarioId, "scenarioId must not be null");
    String resourcePath = CLASSPATH_PREFIX + scenarioId.trim() + ".json";
    try (InputStream in = DanishScenarioCatalog.class.getResourceAsStream(resourcePath)) {
      if (in == null) {
        throw new IllegalArgumentException(
            "Unknown or missing scenario resource on classpath: " + resourcePath);
      }
      return parse(in);
    }
  }

  /** Parses and validates a scenario JSON document from any stream. */
  public static ScenarioDefinition parse(InputStream inputStream) throws IOException {
    Objects.requireNonNull(inputStream, "inputStream must not be null");
    ScenarioJson json = JSON_MAPPER.readValue(inputStream, ScenarioJson.class);
    return toDomain(json);
  }

  private static ScenarioDefinition toDomain(ScenarioJson json) {
    WindVector wind =
        json.wind() != null
            ? WindVector.from(json.wind().fromDirectionTrueDeg(), json.wind().speedKnots())
            : WindVector.CALM;

    List<ScenarioFlightPlan> flights = new ArrayList<>();
    if (json.flights() != null) {
      for (FlightJson f : json.flights()) {
        HelicopterPerformanceProfile profile = resolveProfile(f.profile());
        List<ScenarioWaypoint> waypoints = new ArrayList<>();
        if (f.waypoints() != null) {
          for (WaypointJson wp : f.waypoints()) {
            waypoints.add(
                new ScenarioWaypoint(
                    wp.name(),
                    Wgs84Position.of(wp.latitude(), wp.longitude()),
                    wp.altitudeFeet(),
                    wp.airspeedKnots(),
                    wp.hoverSeconds(),
                    wp.descentFeetPerMinute()));
          }
        }
        flights.add(
            new ScenarioFlightPlan(
                Icao24.of(f.icao24()),
                Callsign.of(f.callsign()),
                f.squawk() != null && !f.squawk().isBlank() ? Squawk.of(f.squawk()) : null,
                profile,
                f.departureDelaySeconds(),
                Wgs84Position.of(f.initialPosition().latitude(), f.initialPosition().longitude()),
                f.initialAltitudeFeet(),
                f.initialHeadingDegrees(),
                f.initialAirspeedKnots(),
                f.onGround(),
                f.loopWaypoints(),
                waypoints));
      }
    }

    return new ScenarioDefinition(
        json.scenarioId(),
        json.name(),
        json.description(),
        json.offshore(),
        wind,
        flights,
        toDomain(json.interference()));
  }

  private static ScenarioInterference toDomain(InterferenceJson json) {
    if (json == null) {
      return null;
    }
    return new ScenarioInterference(
        Wgs84Position.of(json.centre().latitude(), json.centre().longitude()),
        json.radiusNm(),
        json.startSeconds(),
        json.durationSeconds(),
        json.spoofedIcao24().stream().map(Icao24::of).collect(Collectors.toSet()),
        json.jumpNorthNm(),
        json.jumpEastNm());
  }

  private static HelicopterPerformanceProfile resolveProfile(String name) {
    if (name == null || name.isBlank()) {
      throw new IllegalArgumentException("Flight profile name must not be blank");
    }
    return switch (name.trim().toUpperCase()) {
      case "AW139_OFFSHORE" -> HelicopterPerformanceProfile.AW139_OFFSHORE;
      case "H145_HOIST" -> HelicopterPerformanceProfile.H145_HOIST;
      case "AW101_SAR" -> HelicopterPerformanceProfile.AW101_SAR;
      case "R44_TRAINING" -> HelicopterPerformanceProfile.R44_TRAINING;
      default ->
          throw new IllegalArgumentException("Unsupported HelicopterPerformanceProfile: " + name);
    };
  }

  private record ScenarioJson(
      String scenarioId,
      String name,
      String description,
      boolean offshore,
      WindJson wind,
      List<FlightJson> flights,
      InterferenceJson interference) {}

  private record InterferenceJson(
      LatLonJson centre,
      double radiusNm,
      int startSeconds,
      int durationSeconds,
      List<String> spoofedIcao24,
      double jumpNorthNm,
      double jumpEastNm) {}

  private record WindJson(double fromDirectionTrueDeg, double speedKnots) {}

  private record LatLonJson(double latitude, double longitude) {}

  private record FlightJson(
      String icao24,
      String callsign,
      String squawk,
      String profile,
      int departureDelaySeconds,
      LatLonJson initialPosition,
      double initialAltitudeFeet,
      double initialHeadingDegrees,
      double initialAirspeedKnots,
      boolean onGround,
      boolean loopWaypoints,
      List<WaypointJson> waypoints) {}

  private record WaypointJson(
      String name,
      double latitude,
      double longitude,
      double altitudeFeet,
      double airspeedKnots,
      int hoverSeconds,
      Double descentFeetPerMinute) {}
}
