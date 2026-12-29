package dk.helitrack.domain.model;

/**
 * Geometric altitude measured against a physical or geodetic vertical datum ({@link
 * AltitudeReference#WGS84_ELLIPSOID}, {@link AltitudeReference#MEAN_SEA_LEVEL}, or {@link
 * AltitudeReference#GROUND_LEVEL}) rather than standard atmospheric pressure (HT-DOM-02).
 *
 * <p>Rejects {@link AltitudeReference#STANDARD_PRESSURE_1013_25_HPA} and never accepts a bare
 * number without an explicit {@link AltitudeUnit}.
 */
public record GeometricAltitude(double value, AltitudeUnit unit, AltitudeReference reference)
    implements Altitude {

  /** Physical lower bound in feet (allows negative geoid/ellipsoid offsets and sea-level noise). */
  public static final double MIN_FEET = -1_500.0;

  /** Physical upper bound in feet matching ADS-B surveillance limits. */
  public static final double MAX_FEET = 126_750.0;

  public GeometricAltitude {
    if (unit == null) {
      throw new DomainValidationException(
          RejectionCause.INVALID_ALTITUDE, "GeometricAltitude unit must not be null");
    }
    if (reference == null) {
      throw new DomainValidationException(
          RejectionCause.INVALID_ALTITUDE_REFERENCE,
          "GeometricAltitude reference must not be null");
    }
    if (reference == AltitudeReference.STANDARD_PRESSURE_1013_25_HPA) {
      throw new DomainValidationException(
          RejectionCause.INVALID_ALTITUDE_REFERENCE,
          "GeometricAltitude cannot use STANDARD_PRESSURE_1013_25_HPA; use PressureAltitude");
    }
    if (!Double.isFinite(value)) {
      throw new DomainValidationException(
          RejectionCause.INVALID_ALTITUDE, "GeometricAltitude value must be finite: " + value);
    }
    double feet = unit.toFeet(value);
    if (feet < MIN_FEET || feet > MAX_FEET) {
      throw new DomainValidationException(
          RejectionCause.INVALID_ALTITUDE,
          String.format(
              "GeometricAltitude out of range [%.0f ft, %.0f ft]: %.2f %s (%.2f ft)",
              MIN_FEET, MAX_FEET, value, unit.symbol(), feet));
    }
  }

  public static GeometricAltitude of(double value, AltitudeUnit unit, AltitudeReference reference) {
    return new GeometricAltitude(value, unit, reference);
  }

  public static GeometricAltitude aboveEllipsoid(double value, AltitudeUnit unit) {
    return new GeometricAltitude(value, unit, AltitudeReference.WGS84_ELLIPSOID);
  }

  public static GeometricAltitude aboveMeanSeaLevel(double value, AltitudeUnit unit) {
    return new GeometricAltitude(value, unit, AltitudeReference.MEAN_SEA_LEVEL);
  }

  public static GeometricAltitude aboveGroundLevel(double value, AltitudeUnit unit) {
    return new GeometricAltitude(value, unit, AltitudeReference.GROUND_LEVEL);
  }

  public GeometricAltitude toUnit(AltitudeUnit targetUnit) {
    if (targetUnit == null) {
      throw new DomainValidationException(
          RejectionCause.INVALID_ALTITUDE, "Target AltitudeUnit must not be null");
    }
    if (targetUnit == unit) {
      return this;
    }
    double converted = targetUnit == AltitudeUnit.FEET ? inFeet() : inMetres();
    return new GeometricAltitude(converted, targetUnit, reference);
  }
}
