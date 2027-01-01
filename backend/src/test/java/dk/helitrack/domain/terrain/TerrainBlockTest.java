package dk.helitrack.domain.terrain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Random;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class TerrainBlockTest {

  private final TerrainBlock block = new TerrainBlock(new TerrainBlock.Key(72, 617));

  @Test
  @DisplayName("A cell is unknown until it gets a height, and 0 m is a height")
  void unknownIsNotSeaLevel() {
    assertThat(block.highestMetres(5, 6)).isEmpty();
    block.raise(5, 6, 0);
    assertThat(block.highestMetres(5, 6)).hasValue(0);
    assertThat(block.knownCells()).isEqualTo(1);
  }

  @Test
  @DisplayName("A cell keeps the highest height, in any order")
  void keepsTheHighest() {
    block.raise(5, 6, 12);
    block.raise(5, 6, 40);
    block.raise(5, 6, 3);
    assertThat(block.highestMetres(5, 6)).hasValue(40);
  }

  @ParameterizedTest
  @CsvSource({"12.01, 12.1", "12.1, 12.1", "-6.37, -6.3", "170.86, 170.9"})
  @DisplayName("Heights are rounded up, also below sea level")
  void roundsUp(double height, double kept) {
    block.raise(0, 999, height);
    assertThat(block.highestMetres(0, 999)).hasValue(kept);
  }

  @Test
  @DisplayName("HT-TWS-02: no stored height is below the 32-bit number it came from")
  void neverBelowTheSource() {
    Random random = new Random(1);
    for (int i = 0; i < 1_000_000; i++) {
      float height = -100 + random.nextFloat() * 1_100;
      block.raise(i % 1_000, i / 1_000, height);
      double kept = block.highestMetres(i % 1_000, i / 1_000).orElseThrow();
      assertThat(kept >= height && kept < height + 0.1001).as("%s -> %s", height, kept).isTrue();
    }
  }

  @ParameterizedTest
  @ValueSource(doubles = {-9999, 1_001, Double.NaN, Double.POSITIVE_INFINITY})
  @DisplayName("Impossible heights are refused, such as a forgotten no-data value")
  void refusesImpossibleHeights(double height) {
    assertThatThrownBy(() -> block.raise(0, 0, height))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("Combining blocks keeps the highest and what only one of them knows")
  void combines() {
    TerrainBlock other = new TerrainBlock(block.key());
    block.raise(1, 1, 10);
    block.raise(2, 2, 10);
    other.raise(2, 2, 20);
    other.raise(3, 3, 20);
    block.raiseTo(other);
    assertThat(block.highestMetres(1, 1)).hasValue(10);
    assertThat(block.highestMetres(2, 2)).hasValue(20);
    assertThat(block.highestMetres(3, 3)).hasValue(20);
    assertThatThrownBy(() -> block.raiseTo(new TerrainBlock(new TerrainBlock.Key(1, 1))))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("A cell outside the block is refused instead of landing in another row")
  void refusesCellsOutside() {
    assertThatThrownBy(() -> block.raise(1_000, 0, 1)).isInstanceOf(IndexOutOfBoundsException.class);
    assertThatThrownBy(() -> block.highestMetres(0, -1))
        .isInstanceOf(IndexOutOfBoundsException.class);
  }
}
