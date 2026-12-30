package dk.helitrack.domain.obstacle;

import java.util.Objects;

/**
 * 3D clearance evaluation between one aircraft position and one offshore wind turbine obstacle
 * (Sub-Task 2.6.3; {@code HT-OBS-01}).
 */
public record ObstacleClearanceResult(
    TurbineObstacleGeometry obstacle,
    double horizontalCenterDistanceMetres,
    double horizontalClearanceMetres,
    double verticalClearanceMetres,
    double distance3dMetres,
    ClearanceSeverity severity,
    boolean breached,
    boolean estimatedDueToMissingFoundation) {

  public ObstacleClearanceResult {
    Objects.requireNonNull(obstacle, "obstacle must not be null");
    Objects.requireNonNull(severity, "severity must not be null");
    if (!Double.isFinite(horizontalCenterDistanceMetres) || horizontalCenterDistanceMetres < 0.0) {
      throw new IllegalArgumentException("horizontalCenterDistanceMetres must be finite and >= 0");
    }
    if (!Double.isFinite(horizontalClearanceMetres) || horizontalClearanceMetres < 0.0) {
      throw new IllegalArgumentException("horizontalClearanceMetres must be finite and >= 0");
    }
    if (!Double.isFinite(verticalClearanceMetres)) {
      throw new IllegalArgumentException("verticalClearanceMetres must be finite");
    }
    if (!Double.isFinite(distance3dMetres) || distance3dMetres < 0.0) {
      throw new IllegalArgumentException("distance3dMetres must be finite and >= 0");
    }
  }
}
