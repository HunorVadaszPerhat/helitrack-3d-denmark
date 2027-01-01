package dk.helitrack.domain.terrain;

import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.domain.airpicture.FlightPhase;
import dk.helitrack.domain.airpicture.FusedEstimate;
import dk.helitrack.domain.airpicture.GridNorth;
import dk.helitrack.domain.obstacle.Utm32Projection;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Isolated("measures time")
class LookAheadTest {

  private static final Logger log = LoggerFactory.getLogger(LookAheadTest.class);

  private static final int TRACKS = 1_000;
  private static final int BUDGET_MS = 250;

  /** 60 by 60 km of rough hills, 36 million cells. */
  private static TerrainGrid hills;

  @BeforeAll
  static void createHills() {
    List<TerrainBlock> blocks =
        IntStream.range(0, 36).parallel().mapToObj(LookAheadTest::hills).toList();
    hills = new TerrainGrid(blocks);
  }

  @Test
  @DisplayName("3.4.2: 1,000 tracks, 60 s ahead, take at most 250 ms")
  void thousandTracks() {
    Random random = new Random(20270101L);
    List<FusedEstimate> tracks = new ArrayList<>();
    for (int i = 0; i < TRACKS; i++) {
      boolean turning = i % 3 == 0;
      boolean poorPosition = i % 10 == 0;
      tracks.add(
          estimate(
              706_000 + random.nextDouble() * 48_000,
              6_156_000 + random.nextDouble() * 48_000,
              random.nextDouble() * 90,
              random.nextDouble() * 360,
              turning ? random.nextGaussian() * 3 : random.nextGaussian() * 0.1,
              poorPosition ? 1_000 : 30,
              poorPosition ? 20 : 3));
    }

    double[] milliseconds = new double[40];
    int found = 0;
    for (int run = 0; run < milliseconds.length; run++) {
      long start = System.nanoTime();
      for (FusedEstimate track : tracks) {
        found += LookAhead.search(hills, track, 60).highest().isPresent() ? 1 : 0;
      }
      milliseconds[run] = (System.nanoTime() - start) / 1e6;
    }
    double first = milliseconds[0];
    double[] warm = Arrays.copyOfRange(milliseconds, 10, 40);
    Arrays.sort(warm);
    log.info(
        "3.4.2 {} tracks, one thread: median {} ms, 95% {} ms, very first run {} ms",
        TRACKS,
        String.format(Locale.ROOT, "%.1f", warm[15]),
        String.format(Locale.ROOT, "%.1f", warm[28]),
        String.format(Locale.ROOT, "%.1f", first));
    assertThat(found).isEqualTo(TRACKS * milliseconds.length);
    assertThat(warm[28]).isLessThanOrEqualTo(BUDGET_MS);
  }

  @Test
  @DisplayName("A hill ahead appears in the section in which the aircraft reaches it")
  void hillAhead() {
    TerrainBlock block = new TerrainBlock(new TerrainBlock.Key(72, 617));
    for (int i = 0; i < 1_000_000; i++) {
      block.raise(i % 1_000, i / 1_000, 30);
    }
    block.raise(700, 500, 120); // 2,000 m east of the aircraft, 40 s at 50 m/s
    TerrainGrid grid = new TerrainGrid(List.of(block));

    LookAhead ahead = LookAhead.search(grid, estimate(725_000, 6_175_005, 50, 90, 0, 10, 0.5), 60);
    assertThat(ahead.complete()).isTrue();
    assertThat(ahead.highest().orElseThrow().heightMetres()).isEqualTo(120);
    assertThat(ahead.sections())
        .filteredOn(section -> section.ground().highest().orElseThrow().heightMetres() > 30)
        .extracting(LookAhead.Section::fromSeconds)
        .contains(35, 40)
        .allMatch(from -> from >= 30 && from <= 45);

    LookAhead away = LookAhead.search(grid, estimate(725_000, 6_175_005, 50, 270, 0, 10, 0.5), 60);
    assertThat(away.highest().orElseThrow().heightMetres()).isEqualTo(30);
  }

  @Test
  @DisplayName("An aircraft that leaves the known terrain is marked, even if the start is known")
  void leavesTheGrid() {
    LookAhead ahead =
        LookAhead.search(hills, estimate(702_000, 6_180_000, 60, 270, 0, 30, 2), 60);
    assertThat(ahead.sections().getFirst().ground().complete()).isTrue();
    assertThat(ahead.complete()).isFalse();
    assertThat(ahead.highest()).isPresent();
  }

  private static TerrainBlock hills(int number) {
    TerrainBlock.Key key = new TerrainBlock.Key(70 + number % 6, 615 + number / 6);
    TerrainBlock block = new TerrainBlock(key);
    Random random = new Random(number);
    for (int row = 0; row < TerrainBlock.CELLS; row++) {
      for (int column = 0; column < TerrainBlock.CELLS; column++) {
        double wave = Math.sin((column + number * 300) / 60.0) + Math.cos(row / 45.0);
        block.raise(column, row, 60 + 25 * wave + 10 * random.nextDouble());
      }
    }
    return block;
  }

  /** The track is measured from grid north here. */
  private static FusedEstimate estimate(
      double east,
      double north,
      double speed,
      double gridTrack,
      double turnRate,
      double uncertainty,
      double speedUncertainty) {
    Utm32Projection.Wgs84Point point = Utm32Projection.utm32ToWgs84(east, north);
    double turning = Math.abs(turnRate) > 0.5 ? 0.95 : 0.03;
    return new FusedEstimate(
        point.latitudeDegrees(),
        point.longitudeDegrees(),
        speed,
        gridTrack
            + GridNorth.convergenceDegrees(point.latitudeDegrees(), point.longitudeDegrees()),
        turnRate,
        uncertainty,
        speedUncertainty,
        1.5,
        Map.of(FlightPhase.TURN, turning, FlightPhase.CRUISE, 1 - turning),
        Instant.EPOCH);
  }
}
