package dk.helitrack.domain.model;

/**
 * Validated, unit-safe horizontal ground speed over the Earth's surface.
 *
 * <p>Accepts 0 kt (hovering or parked helicopter) up to {@link #MAX_KNOTS} and rejects negative or
 * non-finite values. Always carries an explicit {@link SpeedUnit}.
 */
public record GroundSpeed(double value, SpeedUnit unit) {

  /** Minimum physically possible horizontal ground speed (hover / stationary). */
  public static final double MIN_KNOTS = 0.0;

  /** Upper plausibility bound in knots to reject corrupt surveillance spikes. */
  public static final double MAX_KNOTS = 1_000.0;

  public GroundSpeed {
    if (unit == null) {
      throw new DomainValidationException(
          RejectionCause.INVALID_GROUND_SPEED, "GroundSpeed unit must not be null");
    }
    if (!Double.isFinite(value)) {
      throw new DomainValidationException(
          RejectionCause.INVALID_GROUND_SPEED, "GroundSpeed value must be finite: " + value);
    }
    double knots = unit.toKnots(value);
    if (knots < MIN_KNOTS || knots > MAX_KNOTS) {
      throw new DomainValidationException(
          RejectionCause.INVALID_GROUND_SPEED,
          String.format(
              "GroundSpeed out of range [%.0f kt, %.0f kt]: %.2f %s (%.2f kt)",
              MIN_KNOTS, MAX_KNOTS, value, unit.symbol(), knots));
    }
  }

  public static GroundSpeed of(double value, SpeedUnit unit) {
    return new GroundSpeed(value, unit);
  }

  public double inKnots() {
    return unit.toKnots(value);
  }

  public double inMetresPerSecond() {
    return unit.toMetresPerSecond(value);
  }

  public double inKilometresPerHour() {
    return unit.toKilometresPerHour(value);
  }

  public GroundSpeed toUnit(SpeedUnit targetUnit) {
    if (targetUnit == null) {
      throw new DomainValidationException(
          RejectionCause.INVALID_GROUND_SPEED, "Target SpeedUnit must not be null");
    }
    if (targetUnit == unit) {
      return this;
    }
    double converted =
        switch (targetUnit) {
          case KNOTS -> inKnots();
          case METRES_PER_SECOND -> inMetresPerSecond();
          case KILOMETRES_PER_HOUR -> inKilometresPerHour();
        };
    return new GroundSpeed(converted, targetUnit);
  }
}
