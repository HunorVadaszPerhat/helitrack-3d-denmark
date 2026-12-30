package dk.helitrack.domain.altimetry;

import dk.helitrack.domain.model.AltitudeReference;
import java.util.Objects;

/**
 * Result of converting barometric pressure altitude (1013.25 hPa) to altitude above mean sea level
 * using local QNH (Sub-Task 2.4.2; {@code HT-ALT-01}, {@code HT-ALT-02}, {@code HT-ALT-03}).
 *
 * <p>When pressure data is missing or older than 60 minutes, {@link #corrected()} is {@code false},
 * {@link #reference()} remains {@link AltitudeReference#STANDARD_PRESSURE_1013_25_HPA}, and {@link
 * #uncorrectedReason()} explains why no QNH correction was applied.
 */
public record AltimetryCorrection(
    double pressureAltitudeFeet,
    double altitudeFeet,
    AltitudeReference reference,
    String referenceLabel,
    boolean corrected,
    String uncorrectedReason,
    Double qnhHpa,
    String stationId,
    Long pressureAgeSeconds) {

  public AltimetryCorrection {
    if (!Double.isFinite(pressureAltitudeFeet)) {
      throw new IllegalArgumentException("pressureAltitudeFeet must be finite");
    }
    if (!Double.isFinite(altitudeFeet)) {
      throw new IllegalArgumentException("altitudeFeet must be finite");
    }
    Objects.requireNonNull(reference, "reference must not be null");
    if (referenceLabel == null || referenceLabel.isBlank()) {
      throw new IllegalArgumentException("referenceLabel must not be blank");
    }
    if (corrected && reference != AltitudeReference.MEAN_SEA_LEVEL) {
      throw new IllegalArgumentException(
          "A corrected pressure altitude must be referenced to MEAN_SEA_LEVEL");
    }
    if (!corrected && (uncorrectedReason == null || uncorrectedReason.isBlank())) {
      throw new IllegalArgumentException("uncorrectedReason is required when corrected=false");
    }
  }
}
