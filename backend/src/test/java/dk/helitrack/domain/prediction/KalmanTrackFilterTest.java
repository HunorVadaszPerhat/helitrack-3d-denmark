package dk.helitrack.domain.prediction;

import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.domain.obstacle.Utm32Projection;
import java.time.Instant;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Verification tests for Sub-Task 2.7.2 (Kalman filter: position & velocity state, measurement
 * noise from NACp quality fields, outlier rejection by Mahalanobis innovation gating, and >= 30%
 * position error reduction against raw reports in a noisy scenario).
 */
class KalmanTrackFilterTest {

  private static final Instant T0 = Instant.parse("2026-12-30T10:00:00Z");

  @Test
  @DisplayName(
      "2.7.2: reduces position RMS error by >= 30% against raw reports and rejects gross outliers")
  void reducesPositionErrorByAtLeastThirtyPercentAndRejectsOutliers() {
    Random rng = new Random(20261230L);
    MeasurementNoise nacp8Noise = MeasurementNoise.fromNacp(8); // 45 m horizontal 1-sigma
    double sigmaM = nacp8Noise.horizontalSigmaMetres();

    // True offshore flight departing Esbjerg at 120 kt (61.733 m/s) on track 280 deg for 120 s.
    double speedMps = 120.0 * KinematicState.KNOTS_TO_MPS;
    double trackDeg = 280.0;
    Utm32Projection.Utm32Point startUtm = Utm32Projection.wgs84ToUtm32(55.5259, 8.5534);
    double vxTrue = speedMps * Math.sin(Math.toRadians(trackDeg));
    double vyTrue = speedMps * Math.cos(Math.toRadians(trackDeg));

    Set<Integer> outlierSeconds = Set.of(25, 50, 75, 100);
    KalmanTrackFilter filter = new KalmanTrackFilter();

    double sumSqRawAll = 0.0;
    double sumSqFilteredAll = 0.0;
    double sumSqRawClean = 0.0;
    double sumSqFilteredClean = 0.0;
    int cleanCount = 0;

    int totalSteps = 120;
    for (int t = 0; t < totalSteps; t++) {
      double trueX = startUtm.eastingMetres() + vxTrue * t;
      double trueY = startUtm.northingMetres() + vyTrue * t;
      double trueAlt = 457.2;

      boolean isOutlier = outlierSeconds.contains(t);
      double measX = trueX + rng.nextGaussian() * sigmaM + (isOutlier ? 2500.0 : 0.0);
      double measY = trueY + rng.nextGaussian() * sigmaM + (isOutlier ? -1800.0 : 0.0);
      double measAlt = trueAlt + rng.nextGaussian() * nacp8Noise.verticalSigmaMetres();

      Utm32Projection.Wgs84Point measWgs = Utm32Projection.utm32ToWgs84(measX, measY);
      PositionMeasurement measurement =
          new PositionMeasurement(
              measWgs.latitudeDegrees(),
              measWgs.longitudeDegrees(),
              measAlt,
              t == 0 ? speedMps : null,
              t == 0 ? trackDeg : null,
              nacp8Noise,
              T0.plusSeconds(t));

      KalmanUpdateOutcome outcome = filter.update(measurement);
      if (isOutlier) {
        assertThat(outcome.accepted()).isFalse();
        assertThat(outcome.gateReason()).contains("Innovation gate rejected outlier");
      } else {
        assertThat(outcome.accepted()).isTrue();
      }

      double rawErr = Math.hypot(measX - trueX, measY - trueY);
      double filtErr =
          Math.hypot(
              outcome.state().eastingMetres() - trueX, outcome.state().northingMetres() - trueY);

      sumSqRawAll += rawErr * rawErr;
      sumSqFilteredAll += filtErr * filtErr;

      if (!isOutlier) {
        sumSqRawClean += rawErr * rawErr;
        sumSqFilteredClean += filtErr * filtErr;
        cleanCount++;
      }
    }

    double rmsRawAll = Math.sqrt(sumSqRawAll / totalSteps);
    double rmsFilteredAll = Math.sqrt(sumSqFilteredAll / totalSteps);
    double reductionAllPct = (1.0 - rmsFilteredAll / rmsRawAll) * 100.0;

    double rmsRawClean = Math.sqrt(sumSqRawClean / cleanCount);
    double rmsFilteredClean = Math.sqrt(sumSqFilteredClean / cleanCount);
    double reductionCleanPct = (1.0 - rmsFilteredClean / rmsRawClean) * 100.0;

    System.out.printf(
        Locale.ROOT,
        "[2.7.2] Kalman filter (NACp=8, 45 m 1-sigma + 4 outliers): clean RMS raw=%.2f m -> filtered=%.2f m (%.1f%% reduction); all-reports RMS raw=%.2f m -> filtered=%.2f m (%.1f%% reduction)%n",
        rmsRawClean, rmsFilteredClean, reductionCleanPct, rmsRawAll, rmsFilteredAll, reductionAllPct);

    assertThat(filter.currentState().rejectedOutliers()).isEqualTo(outlierSeconds.size());
    assertThat(filter.currentState().acceptedUpdates())
        .isEqualTo(totalSteps - outlierSeconds.size());
    // Must achieve >= 30% position error reduction even on clean (non-outlier) noisy reports!
    assertThat(reductionCleanPct).isGreaterThanOrEqualTo(30.0);
    assertThat(reductionAllPct).isGreaterThanOrEqualTo(30.0);
  }

  @Test
  @DisplayName(
      "2.7.2: derives measurement noise from NACp quality fields and grows covariance while coasting")
  void respectsQualityFieldsAndGrowsUncertaintyDuringCoasting() {
    MeasurementNoise highQuality = MeasurementNoise.fromNacp(10); // 5 m
    MeasurementNoise lowQuality = MeasurementNoise.fromNacp(6); // 250 m
    assertThat(highQuality.horizontalSigmaMetres()).isLessThan(lowQuality.horizontalSigmaMetres());

    KalmanTrackFilter highFilter = new KalmanTrackFilter();
    KalmanTrackFilter lowFilter = new KalmanTrackFilter();

    highFilter.update(new PositionMeasurement(55.6, 12.6, 300.0, 60.0, 90.0, highQuality, T0));
    lowFilter.update(new PositionMeasurement(55.6, 12.6, 300.0, 60.0, 90.0, lowQuality, T0));

    assertThat(highFilter.currentState().sigmaEastMetres())
        .isLessThan(lowFilter.currentState().sigmaEastMetres());

    // Coasting 30 s ahead monotonically grows position uncertainty.
    KalmanTrackState coast10 = highFilter.predictTo(T0.plusSeconds(10));
    KalmanTrackState coast30 = highFilter.predictTo(T0.plusSeconds(30));
    assertThat(coast10.sigmaEastMetres()).isGreaterThan(highFilter.currentState().sigmaEastMetres());
    assertThat(coast30.sigmaEastMetres()).isGreaterThan(coast10.sigmaEastMetres());
  }
}
