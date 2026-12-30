package dk.helitrack.domain.replay;

import java.time.Instant;
import java.util.Objects;

/**
 * Point-to-point distance, bearing, and vertical separation measurement recorded by an investigator
 * (Sub-Task 3.1.4).
 */
public record DistanceMeasurement(
    String id,
    Instant timestamp,
    String label,
    double fromLatDeg,
    double fromLonDeg,
    double fromAltFt,
    double toLatDeg,
    double toLonDeg,
    double toAltFt,
    double horizontalNm,
    double horizontalMetres,
    double verticalFeet,
    double initialBearingDeg) {

  public DistanceMeasurement {
    if (id == null || id.isBlank()) {
      throw new IllegalArgumentException("id must not be blank");
    }
    Objects.requireNonNull(timestamp, "timestamp must not be null");
    if (label == null || label.isBlank()) {
      throw new IllegalArgumentException("label must not be blank");
    }
    if (horizontalNm < 0 || horizontalMetres < 0 || verticalFeet < 0) {
      throw new IllegalArgumentException("distances and vertical separation must be non-negative");
    }
  }
}
