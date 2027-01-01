package dk.helitrack.adapter.in.simulator;

import dk.helitrack.domain.model.Wgs84Position;
import java.util.Objects;

/**
 * Validated navigation waypoint inside a simulated Danish helicopter flight plan (Sub-Task 1.4.2).
 *
 * @param descentFeetPerMinute greatest sink rate on the way there; null for the greatest that the
 *     helicopter can do, which no pilot would use on an approach
 */
public record ScenarioWaypoint(
    String name,
    Wgs84Position position,
    double altitudeFeet,
    double airspeedKnots,
    int hoverSeconds,
    Double descentFeetPerMinute) {

  public ScenarioWaypoint {
    if (name == null || name.isBlank()) {
      throw new IllegalArgumentException("Waypoint name must not be blank");
    }
    Objects.requireNonNull(position, "Waypoint position must not be null");
    if (!Double.isFinite(altitudeFeet) || altitudeFeet < 0.0) {
      throw new IllegalArgumentException("Waypoint altitudeFeet must be >= 0: " + altitudeFeet);
    }
    if (!Double.isFinite(airspeedKnots) || airspeedKnots <= 0.0) {
      throw new IllegalArgumentException("Waypoint airspeedKnots must be > 0: " + airspeedKnots);
    }
    if (hoverSeconds < 0) {
      throw new IllegalArgumentException("Waypoint hoverSeconds must be >= 0: " + hoverSeconds);
    }
    if (descentFeetPerMinute != null && !(descentFeetPerMinute > 0)) {
      throw new IllegalArgumentException(
          "Waypoint descentFeetPerMinute must be > 0: " + descentFeetPerMinute);
    }
    name = name.trim();
  }
}
