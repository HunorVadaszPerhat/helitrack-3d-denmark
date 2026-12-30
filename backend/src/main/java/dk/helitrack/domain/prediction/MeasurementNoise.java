package dk.helitrack.domain.prediction;

/**
 * 1-sigma surveillance measurement noise derived from aviation position quality fields (ADS-B
 * NACp / NIC per DO-260B) or sensor accuracy specifications (Sub-Task 2.7.2).
 */
public record MeasurementNoise(double horizontalSigmaMetres, double verticalSigmaMetres) {

  public static final double DEFAULT_VERTICAL_SIGMA_METRES = 15.0;

  public MeasurementNoise {
    if (!Double.isFinite(horizontalSigmaMetres) || horizontalSigmaMetres <= 0.0) {
      throw new IllegalArgumentException(
          "horizontalSigmaMetres must be finite and > 0: " + horizontalSigmaMetres);
    }
    if (!Double.isFinite(verticalSigmaMetres) || verticalSigmaMetres <= 0.0) {
      throw new IllegalArgumentException(
          "verticalSigmaMetres must be finite and > 0: " + verticalSigmaMetres);
    }
  }

  /**
   * Maps an ADS-B Navigation Accuracy Category for Position ({@code NACp}, 0–11) to a 1-sigma
   * horizontal position standard deviation in metres.
   */
  public static MeasurementNoise fromNacp(Integer nacp, double verticalSigmaMetres) {
    double horizSigma;
    if (nacp == null || nacp <= 6) {
      horizSigma = 250.0;
    } else {
      horizSigma =
          switch (nacp) {
            case 7 -> 90.0; // EPU < 0.1 NM (185.2 m)
            case 8 -> 45.0; // EPU < 0.05 NM (92.6 m)
            case 9 -> 15.0; // EPU < 30 m
            case 10 -> 5.0; // EPU < 10 m
            default -> 1.5; // NACp >= 11: EPU < 3 m
          };
    }
    return new MeasurementNoise(horizSigma, verticalSigmaMetres);
  }

  public static MeasurementNoise fromNacp(Integer nacp) {
    return fromNacp(nacp, DEFAULT_VERTICAL_SIGMA_METRES);
  }
}
