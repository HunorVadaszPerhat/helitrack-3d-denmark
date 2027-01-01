package dk.helitrack.domain.airpicture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.obstacle.Utm32Projection;
import dk.helitrack.domain.obstacle.Utm32Projection.Utm32Point;
import java.util.Random;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class RadarBiasEstimatorTest {

  private static final Wgs84Position SITE = Wgs84Position.of(55.74, 9.15);
  private static final double RANGE_BIAS = 60.0;
  private static final double AZIMUTH_BIAS_DEGREES = -0.1;

  private final Utm32Point site =
      Utm32Projection.wgs84ToUtm32(SITE.latitudeDegrees(), SITE.longitudeDegrees());
  private final Random random = new Random(1);
  private final RadarBiasEstimator radar =
      new RadarBiasEstimator(SensorProfile.radar(SITE, 40, 0.06));

  @BeforeEach
  void compareWithFiveHundredPlots() {
    for (int i = 0; i < 500; i++) {
      double range = 20_000 + 80_000 * random.nextDouble();
      double azimuth = 2 * Math.PI * random.nextDouble(); // Also across north, where it jumps
      radar.compare(measured(range, azimuth), at(range, azimuth), 15);
    }
  }

  @Test
  @DisplayName("3.3.2: finds the range and azimuth bias and removes them")
  void learnsTheBias() {
    assertThat(radar.rangeBiasMetres()).isCloseTo(RANGE_BIAS, within(8.0));
    assertThat(radar.azimuthBiasDegrees()).isCloseTo(AZIMUTH_BIAS_DEGREES, within(0.012));

    Utm32Point truth = at(60_000, 1);
    Utm32Point corrected =
        radar.correct(
            at(60_000 + RANGE_BIAS, 1 + Math.toRadians(AZIMUTH_BIAS_DEGREES))); // Without noise
    assertThat(distance(truth, corrected)).isLessThan(15);
    assertThat(radar.uncertaintyAt(truth).largestSigma()).isLessThan(15);
  }

  @Test
  @DisplayName("3.3.2: an aircraft that reports a false position does not bend the radar")
  void ignoresFalseReferences() {
    for (int i = 0; i < 500; i++) {
      radar.compare(measured(50_000, 2), at(52_000, 2), 15);
    }
    assertThat(radar.rangeBiasMetres()).isCloseTo(RANGE_BIAS, within(8.0));
  }

  private Utm32Point measured(double range, double azimuth) {
    return at(
        range + RANGE_BIAS + 40 * random.nextGaussian(),
        azimuth + Math.toRadians(AZIMUTH_BIAS_DEGREES + 0.06 * random.nextGaussian()));
  }

  private Utm32Point at(double range, double azimuth) {
    return new Utm32Point(
        site.eastingMetres() + range * Math.sin(azimuth),
        site.northingMetres() + range * Math.cos(azimuth));
  }

  private static double distance(Utm32Point a, Utm32Point b) {
    return Math.hypot(
        a.eastingMetres() - b.eastingMetres(), a.northingMetres() - b.northingMetres());
  }
}
