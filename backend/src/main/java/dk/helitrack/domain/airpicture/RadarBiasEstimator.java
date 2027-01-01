package dk.helitrack.domain.airpicture;

import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.obstacle.Utm32Projection;
import dk.helitrack.domain.obstacle.Utm32Projection.Utm32Point;

/**
 * Learns the constant range and azimuth error of one radar by comparing it with aircraft that also
 * report their satellite position (Sub-Task 3.3.2).
 *
 * <p>One comparison says little, because noise hides the bias. Every aircraft seen by both sensors
 * adds evidence about the <em>same</em> antenna, so the bias is known after a few turns. Until then
 * {@link #uncertaintyAt} makes the filter trust the radar less.
 */
final class RadarBiasEstimator {

  /** What to expect of a radar before anything is known about it. */
  private static final double INITIAL_RANGE_SIGMA_METRES = 100.0;

  private static final double INITIAL_AZIMUTH_SIGMA = Math.toRadians(0.15);

  /** Lets the estimate follow slow changes, such as an antenna that warms up. Per comparison. */
  private static final double DRIFT_RANGE_METRES = 0.05;

  private static final double DRIFT_AZIMUTH = Math.toRadians(0.0001);

  /** 99.9% limit for two values: a jammed or spoofed aircraft must not bend the radar. */
  private static final double GATE = 13.82;

  private final Utm32Point site;
  private final double rangeSigma;
  private final double azimuthSigma;

  private double rangeBias;
  private double azimuthBias;
  private double rangeVariance = square(INITIAL_RANGE_SIGMA_METRES);
  private double azimuthVariance = square(INITIAL_AZIMUTH_SIGMA);

  RadarBiasEstimator(SensorProfile profile) {
    Wgs84Position position = profile.site();
    this.site =
        Utm32Projection.wgs84ToUtm32(position.latitudeDegrees(), position.longitudeDegrees());
    this.rangeSigma = profile.positionSigmaMetres();
    this.azimuthSigma = Math.toRadians(profile.azimuthSigmaDegrees());
  }

  /** Noise of a plot at this place, without the bias. */
  Covariance2 noiseAt(Utm32Point point) {
    return Covariance2.polar(bearing(point), rangeSigma, range(point) * azimuthSigma);
  }

  /** What is still unknown about the bias, seen at this place. */
  Covariance2 uncertaintyAt(Utm32Point point) {
    return Covariance2.polar(
        bearing(point), Math.sqrt(rangeVariance), range(point) * Math.sqrt(azimuthVariance));
  }

  /** Removes the bias known so far from a measured position. */
  Utm32Point correct(Utm32Point measured) {
    double range = range(measured) - rangeBias;
    double bearing = bearing(measured) - azimuthBias;
    return new Utm32Point(
        site.eastingMetres() + range * Math.sin(bearing),
        site.northingMetres() + range * Math.cos(bearing));
  }

  /**
   * Compares a radar plot, not yet corrected, with the satellite position of the same aircraft.
   *
   * @param referenceSigma error of the satellite position at the time of the plot, 1 sigma
   */
  void compare(Utm32Point measured, Utm32Point reference, double referenceSigma) {
    double range = Math.max(range(reference), 1_000.0); // Overhead, a bearing means nothing.
    double rangeError = range(measured) - range(reference) - rangeBias;
    double azimuthError =
        Math.IEEEremainder(bearing(measured) - bearing(reference), 2 * Math.PI) - azimuthBias;

    double rangeNoise = square(rangeSigma) + square(referenceSigma);
    double azimuthNoise = square(azimuthSigma) + square(referenceSigma / range);
    double misfit =
        square(rangeError) / (rangeVariance + rangeNoise)
            + square(azimuthError) / (azimuthVariance + azimuthNoise);
    if (misfit > GATE) {
      return;
    }
    double rangeGain = rangeVariance / (rangeVariance + rangeNoise);
    double azimuthGain = azimuthVariance / (azimuthVariance + azimuthNoise);
    rangeBias += rangeGain * rangeError;
    azimuthBias += azimuthGain * azimuthError;
    rangeVariance = (1 - rangeGain) * rangeVariance + square(DRIFT_RANGE_METRES);
    azimuthVariance = (1 - azimuthGain) * azimuthVariance + square(DRIFT_AZIMUTH);
  }

  double rangeBiasMetres() {
    return rangeBias;
  }

  double azimuthBiasDegrees() {
    return Math.toDegrees(azimuthBias);
  }

  private double range(Utm32Point point) {
    return Math.hypot(
        point.eastingMetres() - site.eastingMetres(),
        point.northingMetres() - site.northingMetres());
  }

  private double bearing(Utm32Point point) {
    return Math.atan2(
        point.eastingMetres() - site.eastingMetres(),
        point.northingMetres() - site.northingMetres());
  }

  private static double square(double value) {
    return value * value;
  }
}
