package dk.helitrack.domain.airpicture;

/** Symmetric 2×2 covariance of an east-north error, in m² or (m/s)² (Sub-Task 3.3.2). */
record Covariance2(double ee, double en, double nn) {

  static final Covariance2 ZERO = new Covariance2(0, 0, 0);

  static Covariance2 circular(double sigma) {
    return new Covariance2(sigma * sigma, 0, sigma * sigma);
  }

  /**
   * Error of a radar plot: short along the line of sight, long across it, because the same angle
   * error moves a distant aircraft farther sideways.
   */
  static Covariance2 polar(double bearingRadians, double alongSigma, double acrossSigma) {
    double sin = Math.sin(bearingRadians);
    double cos = Math.cos(bearingRadians);
    double along = alongSigma * alongSigma;
    double across = acrossSigma * acrossSigma;
    return new Covariance2(
        along * sin * sin + across * cos * cos,
        (along - across) * sin * cos,
        along * cos * cos + across * sin * sin);
  }

  Covariance2 plus(Covariance2 other) {
    return new Covariance2(ee + other.ee, en + other.en, nn + other.nn);
  }

  Covariance2 times(double factor) {
    return new Covariance2(ee * factor, en * factor, nn * factor);
  }

  double determinant() {
    return ee * nn - en * en;
  }

  /** Squared distance (east, north) in units of this covariance. */
  double misfit(double east, double north) {
    return (nn * east * east - 2 * en * east * north + ee * north * north) / determinant();
  }

  /** 1-sigma error in the worst direction. */
  double largestSigma() {
    double middle = (ee + nn) / 2;
    return Math.sqrt(middle + Math.hypot((ee - nn) / 2, en));
  }
}
