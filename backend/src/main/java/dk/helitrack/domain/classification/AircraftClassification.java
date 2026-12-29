package dk.helitrack.domain.classification;

import java.util.Objects;

/**
 * Auditable helicopter classification decision preserving the outcome, confidence, structured
 * {@link ClassificationReason}, human-readable explanation, and the exact input signals observed
 * (Sub-Task 1.3.4).
 */
public record AircraftClassification(
    AircraftClass aircraftClass,
    ClassificationConfidence confidence,
    ClassificationReason reason,
    String explanation,
    Integer emitterCategory,
    String icaoTypeDesignator) {

  public AircraftClassification {
    Objects.requireNonNull(aircraftClass, "aircraftClass must not be null");
    Objects.requireNonNull(confidence, "confidence must not be null");
    Objects.requireNonNull(reason, "reason must not be null");
    if (explanation == null || explanation.isBlank()) {
      throw new IllegalArgumentException("explanation must not be blank");
    }
  }

  public boolean isHelicopter() {
    return aircraftClass == AircraftClass.HELICOPTER;
  }

  public boolean isUnknown() {
    return aircraftClass == AircraftClass.UNKNOWN;
  }
}
