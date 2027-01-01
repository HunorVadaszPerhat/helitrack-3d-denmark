package dk.helitrack.adapter.out.terrain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dk.helitrack.domain.terrain.TerrainBlock;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TerrainConfigurationTest {

  private final TerrainConfiguration configuration = new TerrainConfiguration();

  @TempDir private Path directory;

  @Test
  @DisplayName("3.4.3: terrain is optional, but terrain that was asked for must be there and whole")
  void loadsOrStops() throws IOException {
    assertThat(configuration.terrainGrid(" ").isEmpty()).isTrue();

    assertThatThrownBy(() -> configuration.terrainGrid(directory.toString()))
        .isInstanceOf(IOException.class)
        .hasMessageContaining("There are no terrain files");
    assertThatThrownBy(() -> configuration.terrainGrid(directory.resolve("missing").toString()))
        .isInstanceOf(IOException.class);

    TerrainBlock block = new TerrainBlock(new TerrainBlock.Key(72, 617));
    block.raise(1, 1, 100);
    TerrainBlockFiles files = new TerrainBlockFiles(directory);
    files.save(block);
    assertThat(configuration.terrainGrid(directory.toString()).isEmpty()).isFalse();

    Path file = files.file(block.key());
    byte[] bytes = Files.readAllBytes(file);
    bytes[1_000] ^= 1;
    Files.write(file, bytes);
    assertThatThrownBy(() -> configuration.terrainGrid(directory.toString()))
        .hasMessageContaining("Damaged");
  }
}
