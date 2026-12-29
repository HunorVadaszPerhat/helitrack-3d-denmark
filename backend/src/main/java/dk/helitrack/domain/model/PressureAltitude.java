package dk.helitrack.domain.model;

/**
 * Barometric pressure altitude referenced strictly to the standard atmosphere datum (1013.25 hPa),
 * as broadcast by Mode C / Mode S / ADS-B transponders (HT-DOM-02).
 *
 * <p>Must never be confused with height above mean sea level or WGS-84 ellipsoid height. No public
 * constructor or factory method accepts a bare number without an explicit {@link AltitudeUnit}.
 */
public record PressureAltitude(double value, AltitudeUnit unit) implements Altitude {

  /** ICAO Mode S / ADS-B valid barometric altitude floor in feet. */
  public static final double MIN_FEET = -1_000.0;

  /** ICAO Mode S / ADS-B valid barometric altitude ceiling in feet. */
  public static final double MAX_FEET = 126_750.0;

  public PressureAltitude {
    if (unit == null) {
      throw new DomainValidationException(
          RejectionCause.INVALID_ALTITUDE, "PressureAltitude unit must not be null");
    }
    if (!Double.isFinite(value)) {
      throw new DomainValidationException(
          RejectionCause.INVALID_ALTITUDE, "PressureAltitude value must be finite: " + value);
    }
    double feet = unit.toFeet(value);
    if (feet < MIN_FEET || feet > MAX_FEET) {
      throw new DomainValidationException(
          RejectionCause.INVALID_ALTITUDE,
          String.format(
              "PressureAltitude out of range [%.0f ft, %.0f ft]: %.2f %s (%.2f ft)",
              MIN_FEET, MAX_FEET, value, unit.symbol(), feet));
    }
  }

  public static PressureAltitude of(double value, AltitudeUnit unit) {
    return new PressureAltitude(value, unit);
  }

  @Override
  public AltitudeReference reference() {
    return AltitudeReference.STANDARD_PRESSURE_1013_25_HPA;
  }

  public PressureAltitude toUnit(AltitudeUnit targetUnit) {
    if (targetUnit == null) {
      throw new DomainValidationException(
          RejectionCause.INVALID_ALTITUDE, "Target AltitudeUnit must not be null");
    }
    if (targetUnit == unit) {
      return this;
    }
    double converted = targetUnit == AltitudeUnit.FEET ? inFeet() : inMetres();
    return new PressureAltitude(converted, targetUnit);
  }
}
