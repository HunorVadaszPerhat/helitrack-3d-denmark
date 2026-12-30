package dk.helitrack.domain.prediction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import dk.helitrack.domain.obstacle.Utm32Projection;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Verification tests for Sub-Task 2.7.4 (Conflict detection: crossing, head-on, overtaking, and
 * diverging cases; >= 30 s advance warning {@code HT-PRD-02}; 1,000 tracks <= 200 ms).
 */
class ConflictDetectorTest {

  private static final Instant T0 = Instant.parse("2026-12-30T10:00:00Z");
  private static final ConflictParameters PARAMS = ConflictParameters.defaultOffshore(); // 1 NM, 500 ft, 120 s
  private static final double BASE_E = 480_000.0;
  private static final double BASE_N = 6_150_000.0;

  @Test
  @Tag("HT-PRD-02")
  @DisplayName(
      "HT-PRD-02 / 2.7.4: detects head-on, crossing, and overtaking conflicts >= 30 s ahead and clears diverging & vertically separated pairs")
  void evaluatesHeadOnCrossingOvertakingDivergingAndVerticalSeparation() {
    double speed120Kt = 120.0 * KinematicState.KNOTS_TO_MPS; // 61.733 m/s
    double speed150Kt = 150.0 * KinematicState.KNOTS_TO_MPS; // 77.167 m/s
    double speed90Kt = 90.0 * KinematicState.KNOTS_TO_MPS; // 46.300 m/s

    // 1. HEAD-ON: 10 km apart, closing at 123.47 m/s -> CPA at ~81 s, loss of 1 NM separation at ~66 s (>= 30 s).
    ConflictTrack hA = trackAtUtm("458001", BASE_E - 5000.0, BASE_N, 457.2, speed120Kt, 90.0);
    ConflictTrack hB = trackAtUtm("458002", BASE_E + 5000.0, BASE_N, 457.2, speed120Kt, 270.0);
    ConflictDetectionResult headOn = ConflictDetector.evaluatePair(hA, hB, PARAMS);
    assertThat(headOn.geometry()).isEqualTo(EncounterGeometry.HEAD_ON);
    assertThat(headOn.conflictPredicted()).isTrue();
    assertThat(headOn.horizontalCpaMetres()).isCloseTo(0.0, within(1.0));
    assertThat(headOn.timeToLossOfSeparationSeconds()).isGreaterThanOrEqualTo(30.0);

    // 2. CROSSING: 90 deg tracks converging on (BASE_E, BASE_N) at t = 65 s -> loss of separation at ~44 s (>= 30 s).
    double dist65s = speed120Kt * 65.0;
    ConflictTrack cA = trackAtUtm("458003", BASE_E - dist65s, BASE_N, 457.2, speed120Kt, 90.0);
    ConflictTrack cB = trackAtUtm("458004", BASE_E, BASE_N - dist65s, 457.2, speed120Kt, 0.0);
    ConflictDetectionResult crossing = ConflictDetector.evaluatePair(cA, cB, PARAMS);
    assertThat(crossing.geometry()).isEqualTo(EncounterGeometry.CROSSING);
    assertThat(crossing.conflictPredicted()).isTrue();
    assertThat(crossing.horizontalCpaMetres()).isCloseTo(0.0, within(1.0));
    assertThat(crossing.timeToLossOfSeparationSeconds()).isGreaterThanOrEqualTo(30.0);

    // 3. OVERTAKING: 150 kt trailing 90 kt by 3,500 m (closing at 30.87 m/s) -> loss of 1 NM at ~53 s (>= 30 s).
    ConflictTrack oFast = trackAtUtm("458005", BASE_E, BASE_N, 457.2, speed150Kt, 90.0);
    ConflictTrack oSlow = trackAtUtm("458006", BASE_E + 3500.0, BASE_N, 457.2, speed90Kt, 90.0);
    ConflictDetectionResult overtaking = ConflictDetector.evaluatePair(oFast, oSlow, PARAMS);
    assertThat(overtaking.geometry()).isEqualTo(EncounterGeometry.OVERTAKING);
    assertThat(overtaking.conflictPredicted()).isTrue();
    assertThat(overtaking.horizontalCpaMetres()).isCloseTo(0.0, within(1.0));
    assertThat(overtaking.timeToLossOfSeparationSeconds()).isGreaterThanOrEqualTo(30.0);

    // 4. DIVERGING: already 4 km apart and flying opposite away -> clear.
    ConflictTrack dA = trackAtUtm("458007", BASE_E - 2000.0, BASE_N, 457.2, speed120Kt, 270.0);
    ConflictTrack dB = trackAtUtm("458008", BASE_E + 2000.0, BASE_N, 457.2, speed120Kt, 90.0);
    ConflictDetectionResult diverging = ConflictDetector.evaluatePair(dA, dB, PARAMS);
    assertThat(diverging.geometry()).isEqualTo(EncounterGeometry.DIVERGING);
    assertThat(diverging.conflictPredicted()).isFalse();

    // 5. VERTICALLY SEPARATED: head-on at 1,000 ft (304.8 m > 152.4 m threshold) -> clear.
    ConflictTrack vB = trackAtUtm("458009", BASE_E + 5000.0, BASE_N, 457.2 + 304.8, speed120Kt, 270.0);
    ConflictDetectionResult verticalClear = ConflictDetector.evaluatePair(hA, vB, PARAMS);
    assertThat(verticalClear.conflictPredicted()).isFalse();
  }

  @Test
  @DisplayName("2.7.4: detects conflicts across 1,000 tracks in <= 200 ms using spatial pre-filtering")
  void detectsConflictsAcrossOneThousandTracksWithinTwoHundredMilliseconds() {
    Random rng = new Random(20261230L);
    List<ConflictTrack> tracks = new ArrayList<>(1000);

    // Inject 1 guaranteed head-on conflict pair near Esbjerg + 998 tracks distributed across Denmark/North Sea.
    double speed = 120.0 * KinematicState.KNOTS_TO_MPS;
    tracks.add(trackAtUtm("458A01", 460_000.0, 6_150_000.0, 457.2, speed, 90.0));
    tracks.add(trackAtUtm("458A02", 468_000.0, 6_150_000.0, 457.2, speed, 270.0));

    for (int i = 2; i < 1000; i++) {
      double lat = 54.5 + rng.nextDouble() * 3.3; // 54.5° – 57.8° N
      double lon = 4.5 + rng.nextDouble() * 10.5; // 4.5° – 15.0° E
      double altM = 150.0 + rng.nextDouble() * 2500.0;
      double spd = 30.0 + rng.nextDouble() * 60.0;
      double trk = rng.nextDouble() * 360.0;
      tracks.add(
          new ConflictTrack(
              String.format("45%04X", i),
              new KinematicState(lat, lon, altM, spd, trk, 0.0, 0.0, T0)));
    }

    // JIT warm-up.
    for (int i = 0; i < 5; i++) {
      ConflictDetector.detectConflicts(tracks, PARAMS);
    }

    double[] durationsMs = new double[20];
    List<ConflictDetectionResult> detected = List.of();
    for (int i = 0; i < durationsMs.length; i++) {
      long start = System.nanoTime();
      detected = ConflictDetector.detectConflicts(tracks, PARAMS);
      durationsMs[i] = (System.nanoTime() - start) / 1_000_000.0;
    }

    Arrays.sort(durationsMs);
    double p50 = durationsMs[durationsMs.length / 2];
    double p95 = durationsMs[(int) (durationsMs.length * 0.95)];
    System.out.printf(
        Locale.ROOT,
        "[2.7.4 / HT-PRD-02] 1,000 tracks STCA (20 runs): p50=%.2f ms, p95=%.2f ms (budget <= 200 ms), conflicts=%d%n",
        p50, p95, detected.size());

    assertThat(detected)
        .anyMatch(
            c ->
                (c.aircraftA().equals("458A01") && c.aircraftB().equals("458A02"))
                    || (c.aircraftA().equals("458A02") && c.aircraftB().equals("458A01")));
    assertThat(p95).isLessThanOrEqualTo(200.0);
  }

  private static ConflictTrack trackAtUtm(
      String icao24, double easting, double northing, double altMslM, double speedMps, double trackDeg) {
    Utm32Projection.Wgs84Point wgs = Utm32Projection.utm32ToWgs84(easting, northing);
    return new ConflictTrack(
        icao24,
        new KinematicState(
            wgs.latitudeDegrees(), wgs.longitudeDegrees(), altMslM, speedMps, trackDeg, 0.0, 0.0, T0));
  }
}
