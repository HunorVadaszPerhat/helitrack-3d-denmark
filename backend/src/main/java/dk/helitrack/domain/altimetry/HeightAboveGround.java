package dk.helitrack.domain.altimetry;

import dk.helitrack.domain.model.AltitudeReference;
import java.util.Objects;

/**
 * Helicopter height above ground or sea surface (AGL), derived from QNH-corrected MSL altitude
 * minus sampled local terrain elevation (Sub-Task 2.4.4; {@code HT-ALT-01}).
 */
public record HeightAboveGround(
    double altitudeMslFeet,
    double terrainElevationFeetMsl,
    double heightAglFeet,
    AltitudeReference reference,
    SurfaceType surfaceType,
    String terrainSource,
    boolean onGround) {

  public HeightAboveGround {
    if (!Double.isFinite(altitudeMslFeet)
        || !Double.isFinite(terrainElevationFeetMsl)
        || !Double.isFinite(heightAglFeet)) {
      throw new IllegalArgumentException("altitude and terrain values must be finite");
    }
    Objects.requireNonNull(reference, "reference must not be null");
    Objects.requireNonNull(surfaceType, "surfaceType must not be null");
    if (terrainSource == null || terrainSource.isBlank()) {
      throw new IllegalArgumentException("terrainSource must not be blank");
    }
  }
}
