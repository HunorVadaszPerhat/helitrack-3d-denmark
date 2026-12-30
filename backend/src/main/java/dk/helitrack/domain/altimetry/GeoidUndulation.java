package dk.helitrack.domain.altimetry;

import java.util.Objects;

/**
 * Geoid separation (undulation) {@code N = h_ellipsoid - H_MSL} in metres at a WGS-84 position,
 * together with the geoid model that produced it (Sub-Task 2.4.3).
 */
public record GeoidUndulation(
    double latitude,
    double longitude,
    double undulationMetres,
    GeoidModelId model,
    String modelDescription) {

  private static final double FEET_PER_METRE = 1.0 / 0.3048;

  public GeoidUndulation {
    if (!Double.isFinite(latitude) || latitude < -90.0 || latitude > 90.0) {
      throw new IllegalArgumentException("latitude out of range: " + latitude);
    }
    if (!Double.isFinite(longitude) || longitude < -180.0 || longitude > 180.0) {
      throw new IllegalArgumentException("longitude out of range: " + longitude);
    }
    if (!Double.isFinite(undulationMetres)) {
      throw new IllegalArgumentException("undulationMetres must be finite");
    }
    Objects.requireNonNull(model, "model must not be null");
    if (modelDescription == null || modelDescription.isBlank()) {
      throw new IllegalArgumentException("modelDescription must not be blank");
    }
  }

  /** Converts height above Mean Sea Level (metres) to WGS-84 ellipsoid height (metres). */
  public double mslToEllipsoidMetres(double mslMetres) {
    return mslMetres + undulationMetres;
  }

  /** Converts WGS-84 ellipsoid height (metres) to height above Mean Sea Level (metres). */
  public double ellipsoidToMslMetres(double ellipsoidMetres) {
    return ellipsoidMetres - undulationMetres;
  }

  /** Converts height above Mean Sea Level (feet) to WGS-84 ellipsoid height (feet). */
  public double mslFeetToEllipsoidFeet(double mslFeet) {
    return mslFeet + (undulationMetres * FEET_PER_METRE);
  }
}
