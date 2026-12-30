package dk.helitrack.domain.prediction;

import java.util.Objects;

/**
 * Analytical Closest Point of Approach (CPA) and loss-of-separation prediction between two tracks
 * (Sub-Task 2.7.4; {@code HT-PRD-02}).
 */
public record ConflictDetectionResult(
    String aircraftA,
    String aircraftB,
    EncounterGeometry geometry,
    double timeToCpaSeconds,
    double timeToLossOfSeparationSeconds,
    double horizontalCpaMetres,
    double verticalAtCpaMetres,
    double currentHorizontalMetres,
    double currentVerticalMetres,
    boolean conflictPredicted,
    String reason) {

  public ConflictDetectionResult {
    if (aircraftA == null || aircraftA.isBlank() || aircraftB == null || aircraftB.isBlank()) {
      throw new IllegalArgumentException("aircraftA and aircraftB must not be blank");
    }
    Objects.requireNonNull(geometry, "geometry must not be null");
    if (reason == null || reason.isBlank()) {
      throw new IllegalArgumentException("reason must not be blank");
    }
  }
}
