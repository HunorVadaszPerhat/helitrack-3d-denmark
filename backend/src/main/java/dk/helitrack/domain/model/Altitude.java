package dk.helitrack.domain.model;

/**
 * Common contract for all unit-safe, datum-aware altitude value objects (HT-DOM-02).
 *
 * <p>Sealed to {@link PressureAltitude} and {@link GeometricAltitude} so callers cannot silently
 * confuse barometric pressure altitude with geometric height.
 */
public sealed interface Altitude permits PressureAltitude, GeometricAltitude {

  /** Numeric altitude value expressed in {@link #unit()}. */
  double value();

  /** Unit in which {@link #value()} is stored. */
  AltitudeUnit unit();

  /** Vertical reference datum against which {@link #value()} is measured. */
  AltitudeReference reference();

  /** Returns this altitude converted to feet. */
  default double inFeet() {
    return unit().toFeet(value());
  }

  /** Returns this altitude converted to metres. */
  default double inMetres() {
    return unit().toMetres(value());
  }
}
