package dk.helitrack.domain.airspace;

/**
 * Published lower or upper vertical boundary of an airspace volume (Sub-Task 2.5.1; {@code
 * HT-AIR-02}).
 *
 * <p>A vertical limit without an explicit {@link VerticalDatum} is strictly refused.
 */
public record VerticalLimit(double value, VerticalDatum datum) {

  public VerticalLimit {
    if (datum == null) {
      throw new IllegalArgumentException(
          "Vertical limit datum is mandatory and must not be null (HT-AIR-02)");
    }
    if (!Double.isFinite(value)) {
      throw new IllegalArgumentException("Vertical limit value must be finite: " + value);
    }
    switch (datum) {
      case SFC -> {
        if (value != 0.0) {
          throw new IllegalArgumentException("SFC vertical limit must have value 0.0, got " + value);
        }
      }
      case AGL, FL -> {
        if (value < 0.0) {
          throw new IllegalArgumentException(datum + " vertical limit must be >= 0, got " + value);
        }
      }
      case AMSL -> {
        if (value < -1_000.0) {
          throw new IllegalArgumentException("AMSL vertical limit out of range: " + value);
        }
      }
      case UNL -> {
        if (value < 0.0) {
          throw new IllegalArgumentException("UNL vertical limit must be >= 0, got " + value);
        }
      }
    }
  }

  public static VerticalLimit sfc() {
    return new VerticalLimit(0.0, VerticalDatum.SFC);
  }

  public static VerticalLimit amslFeet(double feet) {
    return new VerticalLimit(feet, VerticalDatum.AMSL);
  }

  public static VerticalLimit aglFeet(double feet) {
    return new VerticalLimit(feet, VerticalDatum.AGL);
  }

  public static VerticalLimit flightLevel(int fl) {
    return new VerticalLimit(fl, VerticalDatum.FL);
  }

  public static VerticalLimit unlimited() {
    return new VerticalLimit(0.0, VerticalDatum.UNL);
  }

  /** Human-readable aviation label (e.g. "SFC", "1500 ft AMSL", "FL095", "UNL"). */
  public String label() {
    return switch (datum) {
      case SFC -> "SFC";
      case UNL -> "UNL";
      case FL -> String.format("FL%03d", Math.round(value));
      case AMSL -> Math.round(value) + " ft AMSL";
      case AGL -> Math.round(value) + " ft AGL";
    };
  }
}
