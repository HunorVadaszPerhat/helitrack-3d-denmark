package dk.helitrack.domain.airpicture;

import dk.helitrack.domain.model.Wgs84Position;

/**
 * What the fusion filter needs to know about the errors of one sensor (Sub-Task 3.3.2).
 *
 * <p>Two kinds of error are kept apart. <strong>Noise</strong> differs from plot to plot and
 * averages out. <strong>Bias</strong> is the same every time, for example an antenna that is turned
 * 0.1° too far, and no amount of averaging removes it: it has to be measured and subtracted.
 *
 * @param kind how the sensor measures a position
 * @param positionSigmaMetres 1-sigma noise of a satellite position whose report does not state its
 *     own accuracy; for a radar, the noise of the measured range
 * @param azimuthSigmaDegrees 1-sigma noise of the measured direction; 0 if not a radar
 * @param velocitySigmaMps 1-sigma noise of the reported velocity, per axis
 * @param site position of the radar antenna; null if not a radar
 */
public record SensorProfile(
    Kind kind,
    double positionSigmaMetres,
    double azimuthSigmaDegrees,
    double velocitySigmaMps,
    Wgs84Position site) {

  public enum Kind {
    /** ADS-B: the aircraft reports its satellite position. It has no bias that we could measure. */
    SATELLITE_POSITION,
    /** Measures range and azimuth from a fixed site. Both can be biased. */
    RADAR
  }

  /**
   * NACp 8 (95% of positions within 0.05 NM), the lowest accuracy that EU Regulation 1207/2011
   * allows for the larger aircraft that must carry ADS-B.
   */
  private static final double ASSUMED_ADSB_SIGMA_METRES = 92.6 / FusedEstimate.SIGMAS_95;

  public SensorProfile {
    if (kind == null || !(positionSigmaMetres > 0) || !(velocitySigmaMps > 0)) {
      throw new IllegalArgumentException("kind must be set and sigmas must be > 0");
    }
    if (kind == Kind.RADAR && (site == null || !(azimuthSigmaDegrees > 0))) {
      throw new IllegalArgumentException("a radar needs a site and an azimuth sigma > 0");
    }
  }

  public static SensorProfile adsb() {
    return new SensorProfile(Kind.SATELLITE_POSITION, ASSUMED_ADSB_SIGMA_METRES, 0, 2.0, null);
  }

  public static SensorProfile radar(
      Wgs84Position site, double rangeSigmaMetres, double azimuthSigmaDegrees) {
    return new SensorProfile(Kind.RADAR, rangeSigmaMetres, azimuthSigmaDegrees, 4.0, site);
  }
}
