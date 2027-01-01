package dk.helitrack.elevation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Random;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The files were written by GDAL 3.12, all with the same heights. */
class GeoTiffTest {

  private static final Path FILES = Path.of("src/test/resources/terrain");

  @ParameterizedTest
  @ValueSource(
      strings = {
        "plain",
        "deflate-strips",
        "deflate-integer-predictor",
        "deflate-float-predictor",
        "lzw-strips",
        "lzw-integer-predictor",
        "lzw-float-predictor",
        "big-endian-integer-predictor",
        "big-endian-float-predictor"
      })
  @DisplayName("Every encoding gives the heights that Java's own reader finds in the plain file")
  void readsAllEncodings(String name) throws IOException {
    float[] expected =
        ImageIO.read(FILES.resolve("plain.tif").toFile())
            .getRaster()
            .getSamples(0, 0, 120, 90, 0, (float[]) null);
    int missing = 0;
    for (int i = 0; i < expected.length; i++) {
      if (expected[i] == -9999) {
        expected[i] = Float.NaN;
        missing++;
      }
    }
    assertThat(missing).isEqualTo(140);

    GeoTiff image = GeoTiff.open(FILES.resolve(name + ".tif"));
    assertThat(image.readHeights()).isEqualTo(expected);
    assertThat(image.width()).isEqualTo(120);
    assertThat(image.height()).isEqualTo(90);
    assertThat(image.west()).isCloseTo(723_000, within(1e-6));
    assertThat(image.north()).isCloseTo(6_172_000, within(1e-6));
    assertThat(image.pixelWidth()).isEqualTo(0.4);
    assertThat(image.pixelHeight()).isEqualTo(0.4);
  }

  @ParameterizedTest
  @CsvSource({
    "refused-zstd, compression 50000",
    "refused-bigtiff, BigTIFF",
    "refused-zone-33, projection 25833"
  })
  @DisplayName("What it does not understand is refused by name, not guessed")
  void refuses(String name, String reason) {
    assertThatThrownBy(() -> GeoTiff.open(FILES.resolve(name + ".tif")).readHeights())
        .isInstanceOf(IOException.class)
        .hasMessageContaining(name)
        .hasMessageContaining(reason);
  }

  @Test
  @DisplayName("A damaged file gives an error that names it, or heights, but no other failure")
  void survivesDamage(@TempDir Path directory) throws IOException {
    Random random = new Random(5);
    Path file = directory.resolve("damaged.tif");
    for (String name : new String[] {"lzw-float-predictor", "deflate-integer-predictor"}) {
      byte[] good = Files.readAllBytes(FILES.resolve(name + ".tif"));
      int refused = 0;
      for (int i = 0; i < 500; i++) {
        byte[] bad =
            i % 2 == 0 ? good.clone() : Arrays.copyOf(good, random.nextInt(good.length));
        // Half of the changes hit the description at the start of the file.
        bad[random.nextInt(Math.max(1, i % 4 == 0 ? Math.min(400, bad.length) : bad.length))] ^=
            (byte) (1 + random.nextInt(255));
        Files.write(file, bad);
        try {
          GeoTiff.open(file).readHeights();
        } catch (IOException ex) {
          assertThat(ex).hasMessageContaining("damaged.tif");
          refused++;
        }
      }
      assertThat(refused).isGreaterThan(250);
    }
  }
}
