package dk.helitrack.domain.altimetry;

import java.util.Objects;

/**
 * Sampled terrain elevation above Mean Sea Level (DVR90) at a WGS-84 position (Sub-Task 2.4.4).
 *
 * <p>Water cells (North Sea, Kattegat, Skagerrak, Øresund, Baltic) report {@code 0.0 m} ({@code 0.0
 * ft}) with {@link SurfaceType#WATER}.
 */
public record TerrainElevation(
    double latitude,
    double longitude,
    double elevationMetresMsl,
    double elevationFeetMsl,
    SurfaceType surfaceType,
    String source) {

  public TerrainElevation {
    if (!Double.isFinite(latitude) || latitude < -90.0 || latitude > 90.0) {
      throw new IllegalArgumentException("latitude out of range: " + latitude);
    }
    if (!Double.isFinite(longitude) || longitude < -180.0 || longitude > 180.0) {
      throw new IllegalArgumentException("longitude out of range: " + longitude);
    }
    if (!Double.isFinite(elevationMetresMsl) || !Double.isFinite(elevationFeetMsl)) {
      throw new IllegalArgumentException("elevation values must be finite");
    }
    Objects.requireNonNull(surfaceType, "surfaceType must not be null");
    if (source == null || source.isBlank()) {
      throw new IllegalArgumentException("source must not be blank");
    }
  }
}
