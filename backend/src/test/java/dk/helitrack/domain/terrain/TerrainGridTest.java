package dk.helitrack.domain.terrain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TerrainGridTest {

  private static final TerrainBlock.Key KEY = new TerrainBlock.Key(72, 617);

  @Test
  @DisplayName("Finds exactly what a look at every cell finds, also across blocks and gaps")
  void sameAsBruteForce() {
    Random random = new Random(11);
    List<TerrainBlock> blocks = new ArrayList<>();
    for (int east = 72; east <= 73; east++) {
      for (int north = 616; north <= 617; north++) {
        blocks.add(hills(new TerrainBlock.Key(east, north), random));
      }
    }
    TerrainGrid grid = new TerrainGrid(blocks);

    int complete = 0;
    int nothing = 0;
    for (int i = 0; i < 400; i++) {
      // Around the corner where the four blocks meet; a few reach beyond all blocks.
      double reach = i % 20 == 0 ? 50_000 : 2_000;
      List<GroundArea.Point> points = new ArrayList<>();
      double east = 730_000 + (random.nextDouble() * 2 - 1) * reach;
      double north = 6_170_000 + (random.nextDouble() * 2 - 1) * reach;
      for (int point = random.nextInt(5); point >= 0; point--) {
        points.add(
            new GroundArea.Point(
                east + random.nextGaussian() * 400, north + random.nextGaussian() * 400));
      }
      GroundArea area = GroundArea.around(points, random.nextDouble() * 300);

      double highest = Double.NEGATIVE_INFINITY;
      boolean allKnown = true;
      for (double e = Math.floor(area.west() / 10) * 10 - 5; e < area.east() + 20; e += 10) {
        for (double n = Math.floor(area.south() / 10) * 10 - 5; n < area.north() + 20; n += 10) {
          if (area.mayTouch(e, n, 10)) {
            double height = height(blocks, e, n);
            allKnown &= !Double.isNaN(height);
            highest = Double.isNaN(height) ? highest : Math.max(highest, height);
          }
        }
      }

      TerrainGrid.Ground ground = grid.highestIn(area);
      assertThat(ground.complete()).as("area %s", i).isEqualTo(allKnown);
      assertThat(
              ground.highest().map(TerrainGrid.Peak::heightMetres).orElse(Double.NEGATIVE_INFINITY))
          .as("area %s", i)
          .isEqualTo(highest);
      ground
          .highest()
          .ifPresent(
              peak -> {
                assertThat(height(blocks, peak.eastMetres(), peak.northMetres()))
                    .isEqualTo(peak.heightMetres());
                assertThat(area.mayTouch(peak.eastMetres(), peak.northMetres(), 10)).isTrue();
              });
      complete += allKnown ? 1 : 0;
      nothing += ground.highest().isEmpty() ? 1 : 0;
    }
    assertThat(complete).isBetween(100, 300); // Both cases have been tested.
    assertThat(nothing).isPositive();
  }

  @Test
  @DisplayName("One high cell counts as soon as its edge lies in the area")
  void findsSingleCells() {
    TerrainBlock block = flat(20);
    block.raise(500, 500, 80); // From 725,000 to 725,010 m east
    TerrainGrid grid = new TerrainGrid(List.of(block));

    GroundArea touching = circle(724_900, 6_175_005, 101);
    GroundArea farAway = circle(724_900, 6_175_005, 90);
    assertThat(grid.highestIn(touching).highest().orElseThrow())
        .isEqualTo(new TerrainGrid.Peak(80, 725_005, 6_175_005));
    assertThat(grid.highestIn(farAway).highest().orElseThrow().heightMetres()).isEqualTo(20);
  }

  @Test
  @DisplayName("Ground without a height is reported, and never taken for low ground")
  void unknownGround() {
    TerrainGrid grid = new TerrainGrid(List.of(flat(-3)));
    assertThat(grid.highestIn(circle(725_000, 6_175_000, 500)).complete()).isTrue();

    TerrainGrid.Ground edge = grid.highestIn(circle(720_100, 6_175_000, 500));
    assertThat(edge.complete()).isFalse();
    assertThat(edge.highest().orElseThrow().heightMetres()).isEqualTo(-3);

    TerrainGrid.Ground outside = grid.highestIn(circle(500_000, 6_100_000, 500));
    assertThat(outside.complete()).isFalse();
    assertThat(outside.highest()).isEmpty();
  }

  @Test
  @DisplayName("The same block twice is refused")
  void refusesDoubles() {
    assertThatThrownBy(() -> new TerrainGrid(List.of(flat(1), flat(2))))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private static GroundArea circle(double east, double north, double radius) {
    return GroundArea.around(List.of(new GroundArea.Point(east, north)), radius);
  }

  private static TerrainBlock flat(double height) {
    TerrainBlock block = new TerrainBlock(KEY);
    for (int i = 0; i < 1_000_000; i++) {
      block.raise(i % 1_000, i / 1_000, height);
    }
    return block;
  }

  /** Rough hills, with lakes of unknown height. */
  private static TerrainBlock hills(TerrainBlock.Key key, Random random) {
    TerrainBlock block = new TerrainBlock(key);
    for (int row = 0; row < 1_000; row++) {
      for (int column = 0; column < 1_000; column++) {
        double wave = Math.sin(column / 37.0) + Math.cos(row / 23.0);
        if (wave > -1.9) {
          block.raise(column, row, 50 + 20 * wave + 5 * random.nextDouble());
        }
      }
    }
    return block;
  }

  private static double height(List<TerrainBlock> blocks, double east, double north) {
    TerrainBlock.Key key = TerrainBlock.Key.at(east, north);
    for (TerrainBlock block : blocks) {
      if (block.key().equals(key)) {
        return block
            .highestMetres(
                (int) ((east - key.westMetres()) / 10), (int) ((north - key.southMetres()) / 10))
            .orElse(Double.NaN);
      }
    }
    return Double.NaN;
  }
}
