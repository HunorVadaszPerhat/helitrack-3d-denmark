package dk.helitrack.adapter.out.terrain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dk.helitrack.domain.terrain.TerrainBlock;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TerrainBlockFilesTest {

  private static final TerrainBlock.Key KEY = new TerrainBlock.Key(72, 617);

  @TempDir Path directory;
  private TerrainBlockFiles files;

  @BeforeEach
  void saveOne() throws IOException {
    files = new TerrainBlockFiles(directory);
    TerrainBlock block = new TerrainBlock(KEY);
    block.raise(3, 7, 44.5);
    block.raise(999, 999, -6.37);
    files.save(block);
  }

  @Test
  @DisplayName("A saved block comes back the same, and nothing else is left in the directory")
  void savesAndLoads() throws IOException {
    TerrainBlock loaded = files.load(KEY).orElseThrow();
    assertThat(loaded.highestMetres(3, 7)).hasValue(44.5);
    assertThat(loaded.highestMetres(999, 999)).hasValue(-6.3);
    assertThat(loaded.knownCells()).isEqualTo(2);
    try (var names = Files.list(directory)) {
      assertThat(names).containsExactly(directory.resolve("terrain_10km_617_72.bin"));
    }
  }

  @Test
  @DisplayName("A missing block is empty, not sea level")
  void missing() throws IOException {
    assertThat(files.load(new TerrainBlock.Key(1, 1))).isEmpty();
  }

  @Test
  @DisplayName("One changed bit is noticed")
  void damaged() throws IOException {
    byte[] data = Files.readAllBytes(files.file(KEY));
    data[1_000_000] ^= 1;
    Files.write(files.file(KEY), data);
    assertThatThrownBy(() -> files.load(KEY)).hasMessageContaining("checksum");
  }

  @Test
  @DisplayName("A file cut short is noticed")
  void cutShort() throws IOException {
    byte[] data = Files.readAllBytes(files.file(KEY));
    Files.write(files.file(KEY), Arrays.copyOf(data, 1_000));
    assertThatThrownBy(() -> files.load(KEY)).hasMessageContaining("size");
  }

  @Test
  @DisplayName("A file under the name of another block is refused")
  void renamed() throws IOException {
    TerrainBlock.Key other = new TerrainBlock.Key(73, 617);
    Files.copy(files.file(KEY), files.file(other));
    assertThatThrownBy(() -> files.load(other)).hasMessageContaining("its name says");
  }
}
