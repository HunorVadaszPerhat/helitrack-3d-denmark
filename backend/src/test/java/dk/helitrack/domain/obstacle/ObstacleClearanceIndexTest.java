package dk.helitrack.domain.obstacle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Unit and performance tests for Sub-Task 2.6.3 (3D obstacle clearance with separate horizontal and
 * vertical margins, nearest-neighbour spatial index, and <= 5 ms per-track latency against every
 * Danish offshore turbine; {@code HT-OBS-01}).
 */
class ObstacleClearanceIndexTest {

  private static final String SOURCE = "Danish Energy Agency (Energistyrelsen)";
  private static final LocalDate DATE = LocalDate.of(2026, 5, 15);

  @Test
  @Tag("HT-OBS-01")
  @DisplayName(
      "HT-OBS-01: alerts with separate horizontal and vertical margins and exact 3D distance")
  void alertsWhenBelowConfiguredHorizontalAndVerticalMargins() {
    // Horns Rev 3 turbine: foundation 14 m + hub 105 m + rotor radius 82 m = 201 m MSL tip height.
    double tx = 417_100.0;
    double ty = 6_172_540.0;
    Utm32Projection.Wgs84Point tWgs = Utm32Projection.utm32ToWgs84(tx, ty);
    WindTurbine turbine =
        new WindTurbine(
            "570715000000003001",
            "Horns Rev 3",
            true,
            tWgs.latitudeDegrees(),
            tWgs.longitudeDegrees(),
            tx,
            ty,
            105.0,
            164.0,
            14.0,
            SOURCE,
            DATE);

    TurbineSpatialIndex index =
        TurbineSpatialIndex.build(List.of(TurbineObstacleGeometry.from(turbine)));
    ClearanceMargins margins = ClearanceMargins.defaultOffshore(); // 500 m horiz, 150 m vert

    // 1. Directly overhead at 600 m MSL -> vertical clearance = +399 m (>= 150 m) -> CLEAR.
    List<ObstacleClearanceResult> highOverhead =
        index.evaluateTrack(tWgs.latitudeDegrees(), tWgs.longitudeDegrees(), 600.0, margins);
    assertThat(highOverhead).hasSize(1);
    assertThat(highOverhead.getFirst().breached()).isFalse();
    assertThat(highOverhead.getFirst().severity()).isEqualTo(ClearanceSeverity.CLEAR);
    assertThat(highOverhead.getFirst().verticalClearanceMetres()).isCloseTo(399.0, within(0.01));

    // 2. Low altitude (150 m MSL, below tip) but 1,000 m east of tower (918 m outside rotor) -> CLEAR.
    Utm32Projection.Wgs84Point farEast = Utm32Projection.utm32ToWgs84(tx + 1000.0, ty);
    List<ObstacleClearanceResult> farAway =
        index.evaluateTrack(farEast.latitudeDegrees(), farEast.longitudeDegrees(), 150.0, margins);
    assertThat(farAway).hasSize(1);
    assertThat(farAway.getFirst().breached()).isFalse();
    assertThat(farAway.getFirst().horizontalClearanceMetres()).isCloseTo(918.0, within(0.5));

    // 3. 382 m east of tower (300 m outside 82 m rotor -> < 500 m) at 301 m MSL (+100 m above tip -> < 150 m):
    //    3D distance = hypot(300, 100) = 316.2278 m -> CAUTION breach.
    Utm32Projection.Wgs84Point cautionPt = Utm32Projection.utm32ToWgs84(tx + 382.0, ty);
    List<ObstacleClearanceResult> caution =
        index.evaluateTrack(
            cautionPt.latitudeDegrees(), cautionPt.longitudeDegrees(), 301.0, margins);
    assertThat(caution).hasSize(1);
    assertThat(caution.getFirst().breached()).isTrue();
    assertThat(caution.getFirst().severity()).isEqualTo(ClearanceSeverity.CAUTION);
    assertThat(caution.getFirst().horizontalClearanceMetres()).isCloseTo(300.0, within(0.5));
    assertThat(caution.getFirst().verticalClearanceMetres()).isCloseTo(100.0, within(0.01));
    assertThat(caution.getFirst().distance3dMetres())
        .isCloseTo(Math.hypot(300.0, 100.0), within(0.5));

    // 4. 182 m east of tower (100 m outside rotor -> < 250 m) at 220 m MSL (+19 m above tip -> < 75 m) -> WARNING.
    Utm32Projection.Wgs84Point warningPt = Utm32Projection.utm32ToWgs84(tx + 182.0, ty);
    List<ObstacleClearanceResult> warning =
        index.evaluateTrack(
            warningPt.latitudeDegrees(), warningPt.longitudeDegrees(), 220.0, margins);
    assertThat(warning).hasSize(1);
    assertThat(warning.getFirst().breached()).isTrue();
    assertThat(warning.getFirst().severity()).isEqualTo(ClearanceSeverity.WARNING);
  }

  @Test
  @Tag("HT-OBS-01")
  @DisplayName(
      "2.6.3: evaluating one track against 1,000 offshore turbines completes well within 5 ms")
  void evaluatesOneTrackAgainstEveryOffshoreTurbineWithinFiveMilliseconds() {
    // Generate 1,000 offshore turbines across 10 Danish wind farm clusters (exceeding Denmark's
    // entire real offshore fleet of ~650 turbines).
    List<TurbineObstacleGeometry> fleet = new ArrayList<>(1000);
    double[][] farmOriginsUtm = {
      {426_000, 6_150_000}, // Horns Rev 1
      {410_000, 6_160_000}, // Horns Rev 2
      {417_000, 6_172_000}, // Horns Rev 3
      {420_000, 6_247_000}, // Thor
      {435_000, 6_210_000}, // Vesterhav Syd/Nord
      {635_000, 6_274_000}, // Anholt
      {751_000, 6_103_000}, // Kriegers Flak
      {675_000, 6_048_000}, // Nysted / Roedsand
      {728_000, 6_178_000}, // Middelgrunden
      {618_000, 6_195_000}, // Samsoe
    };

    int id = 1;
    for (int f = 0; f < farmOriginsUtm.length; f++) {
      double baseX = farmOriginsUtm[f][0];
      double baseY = farmOriginsUtm[f][1];
      for (int row = 0; row < 10; row++) {
        for (int col = 0; col < 10; col++) {
          double x = baseX + col * 650.0;
          double y = baseY + row * 650.0;
          Utm32Projection.Wgs84Point wgs = Utm32Projection.utm32ToWgs84(x, y);
          WindTurbine t =
              new WindTurbine(
                  String.format("570715000000%06d", id++),
                  "Farm-" + (f + 1),
                  true,
                  wgs.latitudeDegrees(),
                  wgs.longitudeDegrees(),
                  x,
                  y,
                  105.0,
                  164.0,
                  14.0,
                  SOURCE,
                  DATE);
          fleet.add(TurbineObstacleGeometry.from(t));
        }
      }
    }

    TurbineSpatialIndex index = TurbineSpatialIndex.build(fleet);
    assertThat(index.size()).isEqualTo(1000);

    ClearanceMargins margins = ClearanceMargins.defaultOffshore();
    // Helicopter flying directly through the densest part of Horns Rev 3 (100 turbines nearby).
    Utm32Projection.Wgs84Point probe =
        Utm32Projection.utm32ToWgs84(417_000 + 3 * 650.0 + 150.0, 6_172_000 + 3 * 650.0 + 120.0);

    // JIT warm-up.
    for (int i = 0; i < 200; i++) {
      index.evaluateTrack(probe.latitudeDegrees(), probe.longitudeDegrees(), 180.0, margins);
    }

    // Measure 500 evaluations.
    double[] elapsedMs = new double[500];
    List<ObstacleClearanceResult> lastResults = List.of();
    for (int i = 0; i < elapsedMs.length; i++) {
      long start = System.nanoTime();
      lastResults =
          index.evaluateTrack(probe.latitudeDegrees(), probe.longitudeDegrees(), 180.0, margins);
      elapsedMs[i] = (System.nanoTime() - start) / 1_000_000.0;
    }

    Arrays.sort(elapsedMs);
    double p50 = elapsedMs[elapsedMs.length / 2];
    double p95 = elapsedMs[(int) (elapsedMs.length * 0.95)];
    double p99 = elapsedMs[(int) (elapsedMs.length * 0.99)];
    double max = elapsedMs[elapsedMs.length - 1];

    System.out.printf(
        "[2.6.3 / HT-OBS-01] 1,000 offshore turbines (500 track queries): p50=%.3f ms, p95=%.3f ms, p99=%.3f ms, max=%.3f ms (budget <= 5.0 ms)%n",
        p50, p95, p99, max);

    assertThat(lastResults).isNotEmpty();
    assertThat(lastResults.getFirst().breached()).isTrue();
    assertThat(p95).isLessThanOrEqualTo(5.0);
    assertThat(p99).isLessThanOrEqualTo(5.0);
  }
}
