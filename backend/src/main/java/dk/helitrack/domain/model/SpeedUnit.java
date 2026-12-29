package dk.helitrack.domain.model;

/**
 * Horizontal ground-speed units used across ADS-B feeds, simulators, and operator displays (ICAO
 * Annex 5).
 *
 * <p>Uses the exact international nautical mile (1,852 m): 1 knot = 1,852 / 3,600 m/s.
 */
public enum SpeedUnit {
  KNOTS("kt"),
  METRES_PER_SECOND("m/s"),
  KILOMETRES_PER_HOUR("km/h");

  /** Exact international knot in metres per second (1,852 m / 3,600 s). */
  public static final double METRES_PER_SECOND_PER_KNOT = 1_852.0 / 3_600.0;

  private final String symbol;

  SpeedUnit(String symbol) {
    this.symbol = symbol;
  }

  public String symbol() {
    return symbol;
  }

  public double toMetresPerSecond(double value) {
    return switch (this) {
      case KNOTS -> value * METRES_PER_SECOND_PER_KNOT;
      case METRES_PER_SECOND -> value;
      case KILOMETRES_PER_HOUR -> value * (1_000.0 / 3_600.0);
    };
  }

  public double toKnots(double value) {
    return switch (this) {
      case KNOTS -> value;
      case METRES_PER_SECOND -> value / METRES_PER_SECOND_PER_KNOT;
      case KILOMETRES_PER_HOUR -> value / 1.852;
    };
  }

  public double toKilometresPerHour(double value) {
    return switch (this) {
      case KNOTS -> value * 1.852;
      case METRES_PER_SECOND -> value * 3.6;
      case KILOMETRES_PER_HOUR -> value;
    };
  }
}
