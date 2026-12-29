package dk.helitrack.adapter.in.simulator;

import dk.helitrack.domain.model.SpeedUnit;

/**
 * Aviation wind vector using standard meteorological/ATC convention: {@code fromDirectionTrueDeg}
 * is the direction the wind blows <b>FROM</b> in degrees True (e.g., {@code 270°} is a westerly
 * wind pushing the aircraft eastward toward {@code 090°}) (Sub-Task 1.4.1).
 */
public record WindVector(double fromDirectionTrueDeg, double speedKnots) {

  /** Zero-wind calm atmosphere. */
  public static final WindVector CALM = new WindVector(0.0, 0.0);

  public WindVector {
    if (!Double.isFinite(fromDirectionTrueDeg)) {
      throw new IllegalArgumentException(
          "Wind direction must be finite: " + fromDirectionTrueDeg);
    }
    if (!Double.isFinite(speedKnots) || speedKnots < 0.0 || speedKnots > 150.0) {
      throw new IllegalArgumentException(
          "Wind speed must be in [0, 150] kt: " + speedKnots);
    }
    fromDirectionTrueDeg = Wgs84Geodesy.normalizeDegrees360(fromDirectionTrueDeg);
  }

  public static WindVector from(double fromDirectionTrueDeg, double speedKnots) {
    return new WindVector(fromDirectionTrueDeg, speedKnots);
  }

  /** Northward component of airmass drift in m/s (negative for a northerly wind from 000°). */
  public double driftNorthMetersPerSecond() {
    double speedMs = SpeedUnit.KNOTS.toMetresPerSecond(speedKnots);
    return -speedMs * Math.cos(Math.toRadians(fromDirectionTrueDeg));
  }

  /** Eastward component of airmass drift in m/s (positive for a westerly wind from 270°). */
  public double driftEastMetersPerSecond() {
    double speedMs = SpeedUnit.KNOTS.toMetresPerSecond(speedKnots);
    return -speedMs * Math.sin(Math.toRadians(fromDirectionTrueDeg));
  }
}
