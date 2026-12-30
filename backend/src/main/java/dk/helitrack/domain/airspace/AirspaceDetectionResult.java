package dk.helitrack.domain.airspace;

import java.util.Objects;

/**
 * Spatial and vertical evaluation result for one aircraft position against one airspace volume
 * (Sub-Task 2.5.3; {@code HT-AIR-02}).
 */
public record AirspaceDetectionResult(
    AirspaceVolume volume,
    AirspaceProximity proximity,
    boolean horizontalInside,
    boolean horizontalApproaching,
    double horizontalDistanceMetres,
    VerticalRelation verticalRelation,
    boolean active) {

  public AirspaceDetectionResult {
    Objects.requireNonNull(volume, "volume must not be null");
    Objects.requireNonNull(proximity, "proximity must not be null");
    Objects.requireNonNull(verticalRelation, "verticalRelation must not be null");
    if (!Double.isFinite(horizontalDistanceMetres) || horizontalDistanceMetres < 0.0) {
      throw new IllegalArgumentException(
          "horizontalDistanceMetres must be finite and >= 0: " + horizontalDistanceMetres);
    }
  }
}
