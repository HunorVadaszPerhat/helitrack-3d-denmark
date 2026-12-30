package dk.helitrack.domain.obstacle;

import java.util.Objects;

/**
 * Three-dimensional obstacle envelope derived from a {@link WindTurbine} register entry (Sub-Task
 * 2.6.2).
 *
 * <p>Because the Danish Energy Agency register measures {@code hubHeightMetres} from the top of the
 * foundation (transition piece), the true Mean Sea Level tip height is:
 * <pre>{@code
 * tipHeightMsl = foundationTop + hubHeight + (rotorDiameter / 2)
 * }</pre>
 *
 * <p>Safety rule: when {@code foundationTopMetres} is missing ({@code null}), it is NEVER taken as
 * zero. Instead, {@code quality} is set to {@link
 * ObstacleGeometryQuality#MISSING_FOUNDATION_HEIGHT}, {@code foundationHeightMissing} is {@code
 * true}, {@code tipHeightMslMetres} remains {@code null}, and {@code warningFlag} carries an
 * explicit operator warning.
 */
public record TurbineObstacleGeometry(
    WindTurbine turbine,
    double rotorRadiusMetres,
    double tipHeightAboveFoundationMetres,
    Double hubHeightMslMetres,
    Double tipHeightMslMetres,
    Double tipHeightMslFeet,
    Double lowerSweptBladeMslMetres,
    boolean foundationHeightMissing,
    ObstacleGeometryQuality quality,
    String warningFlag) {

  public static final double METRES_PER_FOOT = 0.3048;

  public TurbineObstacleGeometry {
    Objects.requireNonNull(turbine, "turbine must not be null");
    Objects.requireNonNull(quality, "quality must not be null");
    if (!Double.isFinite(rotorRadiusMetres) || rotorRadiusMetres <= 0.0) {
      throw new IllegalArgumentException("rotorRadiusMetres must be finite and > 0");
    }
    if (!Double.isFinite(tipHeightAboveFoundationMetres) || tipHeightAboveFoundationMetres <= 0.0) {
      throw new IllegalArgumentException("tipHeightAboveFoundationMetres must be finite and > 0");
    }
    if (foundationHeightMissing && tipHeightMslMetres != null) {
      throw new IllegalArgumentException(
          "tipHeightMslMetres must be null when foundation height is missing (never assume zero)");
    }
    if (!foundationHeightMissing && tipHeightMslMetres == null) {
      throw new IllegalArgumentException(
          "tipHeightMslMetres must be present when foundation height is known");
    }
  }

  /** Computes the exact 3D obstacle geometry for a validated {@link WindTurbine}. */
  public static TurbineObstacleGeometry from(WindTurbine turbine) {
    Objects.requireNonNull(turbine, "turbine must not be null");

    double rotorRadius = turbine.rotorDiameterMetres() / 2.0;
    double tipAboveFoundation = turbine.hubHeightMetres() + rotorRadius;
    Double foundationTop = turbine.foundationTopMetres();

    if (foundationTop == null) {
      return new TurbineObstacleGeometry(
          turbine,
          rotorRadius,
          tipAboveFoundation,
          null,
          null,
          null,
          null,
          true,
          ObstacleGeometryQuality.MISSING_FOUNDATION_HEIGHT,
          "Missing foundation top height: exact MSL tip height unavailable (never assumed zero)");
    }

    double hubMsl = foundationTop + turbine.hubHeightMetres();
    double tipMsl = hubMsl + rotorRadius;
    double tipMslFeet = tipMsl / METRES_PER_FOOT;
    double lowerBladeMsl = hubMsl - rotorRadius;

    return new TurbineObstacleGeometry(
        turbine,
        rotorRadius,
        tipAboveFoundation,
        hubMsl,
        tipMsl,
        tipMslFeet,
        lowerBladeMsl,
        false,
        ObstacleGeometryQuality.COMPLETE,
        null);
  }
}
