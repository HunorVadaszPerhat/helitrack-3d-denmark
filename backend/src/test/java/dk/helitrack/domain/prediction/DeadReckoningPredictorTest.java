package dk.helitrack.domain.prediction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Locale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Verification tests for Sub-Task 2.7.1 (Dead reckoning: Constant Velocity vs Constant Turn Rate
 * on the WGS-84 ellipsoid at 5, 10, and 30 s for straight and rate-one turning flight).
 */
class DeadReckoningPredictorTest {

  private static final double SPEED_120_KT_MPS = 120.0 * KinematicState.KNOTS_TO_MPS;
  private static final Instant T0 = Instant.parse("2026-12-30T10:00:00Z");

  @Test
  @DisplayName("Vincenty direct and inverse formulas round-trip Esbjerg-to-Tyra East within 1 mm")
  void vincentyDirectAndInverseRoundTrip() {
    // 128 NM (~237,056 m) westbound from Esbjerg (55.5259 N, 8.5534 E) on track 275 deg.
    double dist = 237_056.0;
    Wgs84Ellipsoid.DirectResult dest =
        Wgs84Ellipsoid.direct(55.5259, 8.5534, 275.0, dist);
    double measured =
        Wgs84Ellipsoid.distanceMetres(
            55.5259, 8.5534, dest.latitudeDegrees(), dest.longitudeDegrees());
    assertThat(measured).isCloseTo(dist, within(0.001));
  }

  @Test
  @DisplayName(
      "2.7.1: reproduces straight and 3 deg/s rate-one turn error table at 5, 10, and 30 s on WGS-84")
  void evaluatesErrorTableAtFiveTenAndThirtySecondsForStraightAndTurningFlight() {
    // Reference offshore helicopter departing Esbjerg at 120 kt, 457.2 m (1,500 ft) MSL, track 270 deg.
    KinematicState straight =
        new KinematicState(55.5259, 8.5534, 457.2, SPEED_120_KT_MPS, 270.0, 0.0, 0.0, T0);
    KinematicState turning =
        new KinematicState(55.5259, 8.5534, 457.2, SPEED_120_KT_MPS, 270.0, 0.0, 3.0, T0);

    double[] horizons = {5.0, 10.0, 30.0};
    double[] expectedCvTurnErrorsM = {40.0, 160.0, 1358.0};

    System.out.println(
        "[2.7.1] Dead Reckoning Error Table (120 kt, WGS-84 ellipsoid, Esbjerg 55.5259 N 8.5534 E):");
    for (int i = 0; i < horizons.length; i++) {
      double h = horizons[i];

      // 1. Straight flight (0 deg/s)
      Wgs84Ellipsoid.DirectResult straightTruth =
          DeadReckoningPredictor.integrateEllipsoidalTruth(straight, h);
      PredictedPosition straightCv = DeadReckoningPredictor.predictConstantVelocity(straight, h);
      PredictedPosition straightCtr = DeadReckoningPredictor.predictConstantTurnRate(straight, h);

      double straightCvErr =
          Wgs84Ellipsoid.distanceMetres(
              straightTruth.latitudeDegrees(),
              straightTruth.longitudeDegrees(),
              straightCv.latitudeDegrees(),
              straightCv.longitudeDegrees());
      double straightCtrErr =
          Wgs84Ellipsoid.distanceMetres(
              straightTruth.latitudeDegrees(),
              straightTruth.longitudeDegrees(),
              straightCtr.latitudeDegrees(),
              straightCtr.longitudeDegrees());

      assertThat(straightCvErr).isLessThan(0.1);
      assertThat(straightCtrErr).isLessThan(0.1);
      assertThat(straightCv.predicted()).isTrue();
      assertThat(straightCtr.predicted()).isTrue();

      // 2. Rate-one turn (3 deg/s)
      Wgs84Ellipsoid.DirectResult turnTruth =
          DeadReckoningPredictor.integrateEllipsoidalTruth(turning, h);
      PredictedPosition turnCv = DeadReckoningPredictor.predictConstantVelocity(turning, h);
      PredictedPosition turnCtr = DeadReckoningPredictor.predictConstantTurnRate(turning, h);

      double turnCvErr =
          Wgs84Ellipsoid.distanceMetres(
              turnTruth.latitudeDegrees(),
              turnTruth.longitudeDegrees(),
              turnCv.latitudeDegrees(),
              turnCv.longitudeDegrees());
      double turnCtrErr =
          Wgs84Ellipsoid.distanceMetres(
              turnTruth.latitudeDegrees(),
              turnTruth.longitudeDegrees(),
              turnCtr.latitudeDegrees(),
              turnCtr.longitudeDegrees());

      System.out.printf(
          Locale.ROOT,
          "  t=%2.0fs | straight CV=%.3fm CTR=%.3fm | turn(3deg/s) CV=%.2fm (roadmap ~%.0fm) CTR=%.3fm%n",
          h, straightCvErr, straightCtrErr, turnCvErr, expectedCvTurnErrorsM[i], turnCtrErr);

      // CV matches the roadmap reference figure (~40 m, ~160 m, ~1,358 m) within 2 m.
      assertThat(turnCvErr).isCloseTo(expectedCvTurnErrorsM[i], within(2.0));
      // CTR tracks the ellipsoidal turning truth to within 1.0 m across the entire 30 s horizon.
      assertThat(turnCtrErr).isLessThan(1.0);
    }

    // Confirm the committed error table document exists in the repository (Sub-Task 2.7.1 "Done when").
    Path repoErrorTable = Path.of("../docs/verification/dead-reckoning-error-table.md");
    assertThat(Files.exists(repoErrorTable)).isTrue();
  }
}
