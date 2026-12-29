package dk.helitrack.adapter.in.simulator;

import dk.helitrack.domain.model.Callsign;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.Squawk;
import dk.helitrack.domain.model.Wgs84Position;
import java.util.List;
import java.util.Objects;

/**
 * Flight plan for one simulated helicopter inside a {@link ScenarioDefinition} (Sub-Task 1.4.2).
 *
 * <p>Enforces strictly invented {@code SIM*} callsigns so public demos never resemble real Danish
 * medical, police, or military callsigns.
 */
public record ScenarioFlightPlan(
    Icao24 icao24,
    Callsign callsign,
    Squawk squawk,
    HelicopterPerformanceProfile profile,
    int departureDelaySeconds,
    Wgs84Position initialPosition,
    double initialAltitudeFeet,
    double initialHeadingDegrees,
    double initialAirspeedKnots,
    boolean onGround,
    boolean loopWaypoints,
    List<ScenarioWaypoint> waypoints) {

  public ScenarioFlightPlan {
    Objects.requireNonNull(icao24, "icao24 must not be null");
    Objects.requireNonNull(callsign, "callsign must not be null");
    if (!callsign.value().startsWith("SIM")) {
      throw new IllegalArgumentException(
          "Simulated flight callsigns must be invented with prefix 'SIM': " + callsign.value());
    }
    Objects.requireNonNull(profile, "profile must not be null");
    if (departureDelaySeconds < 0) {
      throw new IllegalArgumentException("departureDelaySeconds must be >= 0");
    }
    Objects.requireNonNull(initialPosition, "initialPosition must not be null");
    if (!Double.isFinite(initialAltitudeFeet)
        || initialAltitudeFeet < profile.minAltitudeFeet()
        || initialAltitudeFeet > profile.serviceCeilingFeet()) {
      throw new IllegalArgumentException(
          "initialAltitudeFeet out of profile envelope: " + initialAltitudeFeet);
    }
    if (!Double.isFinite(initialAirspeedKnots)
        || initialAirspeedKnots < 0.0
        || initialAirspeedKnots > profile.maxAirspeedKnots()) {
      throw new IllegalArgumentException(
          "initialAirspeedKnots out of profile envelope: " + initialAirspeedKnots);
    }
    initialHeadingDegrees = Wgs84Geodesy.normalizeDegrees360(initialHeadingDegrees);
    waypoints = List.copyOf(Objects.requireNonNull(waypoints, "waypoints must not be null"));
    if (waypoints.isEmpty()) {
      throw new IllegalArgumentException("ScenarioFlightPlan must contain at least one waypoint");
    }
    for (ScenarioWaypoint wp : waypoints) {
      if (wp.airspeedKnots() > profile.maxAirspeedKnots()) {
        throw new IllegalArgumentException(
            "Waypoint '" + wp.name() + "' speed exceeds profile max: " + wp.airspeedKnots());
      }
      if (wp.altitudeFeet() > profile.serviceCeilingFeet()) {
        throw new IllegalArgumentException(
            "Waypoint '" + wp.name() + "' altitude exceeds profile ceiling: " + wp.altitudeFeet());
      }
    }
  }
}
