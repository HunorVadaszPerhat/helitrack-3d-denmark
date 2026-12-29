package dk.helitrack.domain.model;

/**
 * Vertical distance units used in aviation telemetry and airspace definitions (ICAO Annex 5).
 *
 * <p>Uses the exact international foot definition: 1 foot = 0.3048 metres.
 */
public enum AltitudeUnit {
  FEET("ft"),
  METRES("m");

  /** Exact ICAO Annex 5 / international foot factor in metres per foot. */
  public static final double METRES_PER_FOOT = 0.3048;

  private final String symbol;

  AltitudeUnit(String symbol) {
    this.symbol = symbol;
  }

  public String symbol() {
    return symbol;
  }

  public double toFeet(double value) {
    return switch (this) {
      case FEET -> value;
      case METRES -> value / METRES_PER_FOOT;
    };
  }

  public double toMetres(double value) {
    return switch (this) {
      case FEET -> value * METRES_PER_FOOT;
      case METRES -> value;
    };
  }
}
