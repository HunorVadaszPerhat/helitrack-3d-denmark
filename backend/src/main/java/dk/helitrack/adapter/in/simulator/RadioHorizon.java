package dk.helitrack.adapter.in.simulator;

/**
 * Line-of-sight radio horizon for 1090 MHz ADS-B reception (Sub-Task 1.4.3).
 *
 * <p>Radio at these frequencies travels in straight lines, slightly bent by the atmosphere. Using
 * the standard 4/3-earth refraction model, the distance to the horizon from an antenna at height
 * {@code h} feet is {@code 1.23 * sqrt(h)} nautical miles. A receiver can hear an aircraft while
 * the two horizons overlap, so the maximum range is the sum of the antenna's and the aircraft's
 * own horizons.
 *
 * <p>Worked example from the roadmap: a coastal antenna at 100 ft sees a helicopter at 1,500 ft out
 * to {@code 1.23 * (10 + 38.7) = 59.9 NM}, which is why Esbjerg loses its offshore shuttles about
 * 60 NM out, long before Tyra East at 128 NM.
 */
public final class RadioHorizon {

  /** Radio horizon coefficient: nautical miles per square root of height in feet (4/3 earth). */
  public static final double NM_PER_SQRT_FOOT = 1.23;

  private RadioHorizon() {}

  /** Distance in nautical miles from a point at {@code heightFeet} to its own radio horizon. */
  public static double horizonNauticalMiles(double heightFeet) {
    requireFinite(heightFeet, "heightFeet");
    return NM_PER_SQRT_FOOT * Math.sqrt(Math.max(0.0, heightFeet));
  }

  /** Maximum line-of-sight range between an antenna and an aircraft, both above mean sea level. */
  public static double lineOfSightNauticalMiles(double antennaHeightFeet, double aircraftHeightFeet) {
    return horizonNauticalMiles(antennaHeightFeet) + horizonNauticalMiles(aircraftHeightFeet);
  }

  /** Lowest aircraft altitude (feet above sea level) that remains visible at {@code rangeNm}. */
  public static double minimumVisibleAltitudeFeet(double antennaHeightFeet, double rangeNm) {
    requireFinite(rangeNm, "rangeNm");
    double remainingHorizonNm = rangeNm - horizonNauticalMiles(antennaHeightFeet);
    if (remainingHorizonNm <= 0.0) {
      return 0.0;
    }
    double sqrtFeet = remainingHorizonNm / NM_PER_SQRT_FOOT;
    return sqrtFeet * sqrtFeet;
  }

  private static void requireFinite(double value, String name) {
    if (!Double.isFinite(value)) {
      throw new IllegalArgumentException(name + " must be finite: " + value);
    }
  }
}
