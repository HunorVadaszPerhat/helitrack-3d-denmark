package dk.helitrack.domain.prediction;

/**
 * Horizontal 95% confidence uncertainty ellipse derived from Kalman filter position standard
 * deviations (Sub-Task 2.7.3).
 *
 * <p>Uses the 2-DOF chi-squared 95% scale factor {@code sqrt(5.9915) = 2.4477} so the ellipse
 * grows monotonically while a track coasts without fresh surveillance reports.
 */
public record UncertaintyEllipse(
    double semiMajorMetres,
    double semiMinorMetres,
    double orientationDegrees,
    double confidenceLevel) {

  /** 2-DOF chi-squared 95% confidence radial scale factor: sqrt(5.9914645). */
  public static final double CHI_SQ_95_SCALE = 2.44774683;

  public UncertaintyEllipse {
    if (!Double.isFinite(semiMajorMetres) || semiMajorMetres < 0.0) {
      throw new IllegalArgumentException("semiMajorMetres must be finite and >= 0");
    }
    if (!Double.isFinite(semiMinorMetres)
        || semiMinorMetres < 0.0
        || semiMinorMetres > semiMajorMetres + 1e-9) {
      throw new IllegalArgumentException(
          "semiMinorMetres must be finite, >= 0, and <= semiMajorMetres");
    }
    if (!Double.isFinite(confidenceLevel) || confidenceLevel <= 0.0 || confidenceLevel >= 1.0) {
      throw new IllegalArgumentException("confidenceLevel must be in (0, 1)");
    }
    orientationDegrees = Wgs84Ellipsoid.normalizeBearing(orientationDegrees);
  }

  /** Computes a 95% confidence ellipse from 1-sigma East and North Kalman standard deviations. */
  public static UncertaintyEllipse fromSigmas95(double sigmaEastMetres, double sigmaNorthMetres) {
    double e95 = Math.max(0.0, sigmaEastMetres) * CHI_SQ_95_SCALE;
    double n95 = Math.max(0.0, sigmaNorthMetres) * CHI_SQ_95_SCALE;
    if (e95 >= n95) {
      return new UncertaintyEllipse(e95, n95, 90.0, 0.95);
    }
    return new UncertaintyEllipse(n95, e95, 0.0, 0.95);
  }

  /** Area of the 95% uncertainty ellipse in square metres. */
  public double areaSquareMetres() {
    return Math.PI * semiMajorMetres * semiMinorMetres;
  }
}
