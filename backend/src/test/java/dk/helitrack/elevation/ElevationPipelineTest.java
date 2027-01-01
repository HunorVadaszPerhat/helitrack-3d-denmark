package dk.helitrack.elevation;

import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.adapter.out.terrain.TerrainBlockFiles;
import dk.helitrack.domain.terrain.TerrainBlock;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.OptionalDouble;
import java.util.Random;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** {@code HT-TWS-02}: the grid is never lower than the source data within any cell. */
class ElevationPipelineTest {

  /** One square kilometre of the height model is 2,500 by 2,500 heights. */
  private static final int SIDE = 2_500;

  private static final double PIXEL = 0.4;

  @TempDir Path directory;
  private Path source;
  private Path grid;
  private final ByteArrayOutputStream output = new ByteArrayOutputStream();

  @BeforeEach
  void createSourceDirectory() throws IOException {
    source = Files.createDirectory(directory.resolve("source"));
    grid = directory.resolve("grid");
  }

  @Test
  @DisplayName("HT-TWS-02: no source height is above the grid in 1,000 random cells")
  void thousandRandomCells() throws IOException {
    float[] heights = hillsWithMasts();
    // Four blocks of 10 km meet in the middle of this square kilometre.
    write("hills.tif", 729_500, 6_170_500, SIDE, SIDE, PIXEL, heights);

    assertThat(run("build", source, grid)).isZero();
    assertThat(run("check", source, grid, "1000", "42")).isZero();
    assertThat(output.toString()).contains("4 blocks", "1000 of 1000 cells checked, 0 with");

    // The same once more for every cell, straight from the heights, without the code of the check.
    double[][] highest = new double[100][100];
    for (int y = 0; y < SIDE; y++) {
      for (int x = 0; x < SIDE; x++) {
        double[] row = highest[99 - y / 25];
        row[x / 25] = Math.max(row[x / 25], heights[y * SIDE + x]);
      }
    }
    TerrainBlockFiles files = new TerrainBlockFiles(grid);
    for (int part = 0; part < 4; part++) {
      int right = part % 2;
      int upper = part / 2;
      TerrainBlock block =
          files.load(new TerrainBlock.Key(72 + right, 616 + upper)).orElseThrow();
      assertThat(block.knownCells()).isEqualTo(2_500);
      for (int row = 0; row < 50; row++) {
        for (int column = 0; column < 50; column++) {
          double kept =
              block
                  .highestMetres(right == 0 ? 950 + column : column, upper == 0 ? 950 + row : row)
                  .orElseThrow();
          double real = highest[row + 50 * upper][column + 50 * right];
          assertThat(kept >= real && kept < real + 0.1001).as("%s, %s", kept, real).isTrue();
        }
      }
    }
  }

  @Test
  @DisplayName("The check finds a grid that keeps the average")
  void findsAverages() throws IOException {
    float[] heights = hillsWithMasts();
    write("hills.tif", 720_000, 6_171_000, SIDE, SIDE, PIXEL, heights);
    TerrainBlock averages = new TerrainBlock(new TerrainBlock.Key(72, 617));
    for (int row = 0; row < 100; row++) {
      for (int column = 0; column < 100; column++) {
        double sum = 0;
        for (int i = 0; i < 625; i++) {
          sum += heights[((99 - row) * 25 + i / 25) * SIDE + column * 25 + i % 25];
        }
        averages.raise(column, row, sum / 625);
      }
    }
    new TerrainBlockFiles(grid).save(averages);

    assertThat(run("check", source, grid, "1000", "42")).isOne();
    assertThat(output.toString()).contains("TOO LOW", "FAILED");
  }

  @Test
  @DisplayName("The check finds cells that the grid does not know")
  void findsMissingCells() throws IOException {
    write("flat.tif", 720_000, 6_171_000, 100, 100, 10, filled(10_000, 5));
    assertThat(run("check", source, grid, "100")).isOne();
    assertThat(output.toString()).contains("grid unknown");
  }

  @Test
  @DisplayName("A pixel raises every cell that it touches, and no neighbour that it only borders")
  void pixelsAcrossCells() throws IOException {
    // One height of 4 by 4 m, across the corner of four cells
    write("corner.tif", 720_018, 6_170_022, 1, 1, 4, 50);
    // One height that fills exactly one cell
    write("aligned.tif", 720_100, 6_170_110, 1, 1, 10, 60);
    assertThat(run("build", source, grid)).isZero();

    TerrainBlock block = block();
    assertThat(block.knownCells()).isEqualTo(5);
    assertThat(block.highestMetres(1, 1)).hasValue(50);
    assertThat(block.highestMetres(2, 2)).hasValue(50);
    assertThat(block.highestMetres(10, 10)).hasValue(60);
  }

  @Test
  @DisplayName("Parts can be added later, and can only raise what is there")
  void addsParts() throws IOException {
    write("first.tif", 720_000, 6_170_010, 2, 1, 10, 30, 30);
    assertThat(run("build", source, grid)).isZero();
    Files.delete(source.resolve("first.tif"));
    write("second.tif", 720_000, 6_170_010, 3, 1, 10, 20, 40, 10);
    assertThat(run("build", source, grid)).isZero();

    assertThat(block().highestMetres(0, 0)).hasValue(30);
    assertThat(block().highestMetres(1, 0)).hasValue(40);
    assertThat(block().highestMetres(2, 0)).hasValue(10);
  }

  @Test
  @DisplayName("Bad sources are named, leave no trace, and the others are still used")
  void badSources() throws IOException {
    write("good.tif", 720_000, 6_170_010, 1, 1, 10, 30);
    write("wrong-height.tif", 720_500, 6_170_010, 2, 1, 10, 70, -32_767);
    Files.writeString(source.resolve("text.tif"), "not an image");

    assertThat(run("build", source, grid)).isOne();
    assertThat(output.toString())
        .contains("wrong-height.tif: not a height in Denmark: -32767.0 m")
        .contains("text.tif")
        .contains("3 source files, 1 blocks of 10 km written, 2 problems");
    assertThat(block().knownCells()).isOne();
  }

  @Test
  @DisplayName("Cells without any source height stay unknown, and are not sea level")
  void noData() throws IOException {
    write("coast.tif", 720_000, 6_170_010, 2, 1, 10, 3, -9999);
    assertThat(run("build", source, grid)).isZero();
    assertThat(block().highestMetres(0, 0)).hasValue(3);
    assertThat(block().highestMetres(1, 0)).isEqualTo(OptionalDouble.empty());
  }

  @Test
  @DisplayName("No sources or wrong arguments are not a success")
  void wrongUse() {
    assertThat(run("build", source, grid)).isOne();
    assertThat(run("check", source, grid)).isOne();
    assertThat(run("build", directory.resolve("missing"), grid)).isOne();
    assertThat(run("check", source, grid, "many")).isEqualTo(2);
    assertThat(run("average", source, grid)).isEqualTo(2);
    assertThat(run("build")).isEqualTo(2);
    assertThat(output.toString()).contains("Usage:");
  }

  private TerrainBlock block() throws IOException {
    return new TerrainBlockFiles(grid).load(new TerrainBlock.Key(72, 617)).orElseThrow();
  }

  private int run(Object... args) {
    PrintStream out = new PrintStream(output, true, StandardCharsets.UTF_8);
    return ElevationPipelineMain.run(
        Arrays.stream(args).map(Object::toString).toArray(String[]::new), out);
  }

  private static float[] filled(int count, float height) {
    float[] heights = new float[count];
    Arrays.fill(heights, height);
    return heights;
  }

  /** Hills with a little noise, and 300 single heights that rise 12 m above their surroundings. */
  private static float[] hillsWithMasts() {
    Random random = new Random(7);
    float[] heights = new float[SIDE * SIDE];
    for (int i = 0; i < heights.length; i++) {
      int x = i % SIDE;
      int y = i / SIDE;
      heights[i] =
          (float) (60 + 20 * Math.sin(x / 300.0) + 15 * Math.cos(y / 210.0) + random.nextFloat());
    }
    for (int i = 0; i < 300; i++) {
      heights[random.nextInt(heights.length)] += 12;
    }
    return heights;
  }

  /** Writes an uncompressed GeoTIFF; {@code north} is its upper edge. */
  private void write(
      String name, double west, double north, int width, int height, double pixel, float... heights)
      throws IOException {
    int tagCount = 13;
    int numbers = 8 + 2 + tagCount * 12 + 4;
    int image = numbers + 72 + 16 + 6;
    ByteBuffer file = ByteBuffer.allocate(image + heights.length * 4);
    file.putShort((short) 0x4D4D).putShort((short) 42).putInt(8).putShort((short) tagCount);
    tag(file, 256, 4, 1, width);
    tag(file, 257, 4, 1, height);
    tag(file, 258, 4, 1, 32);
    tag(file, 259, 4, 1, 1);
    tag(file, 273, 4, 1, image);
    tag(file, 277, 4, 1, 1);
    tag(file, 278, 4, 1, height);
    tag(file, 279, 4, 1, heights.length * 4);
    tag(file, 339, 4, 1, 3);
    tag(file, 33550, 12, 3, numbers);
    tag(file, 33922, 12, 6, numbers + 24);
    tag(file, 34735, 3, 8, numbers + 72);
    tag(file, 42113, 2, 6, numbers + 88);
    file.putInt(0);
    file.putDouble(pixel).putDouble(pixel).putDouble(0);
    file.putDouble(0).putDouble(0).putDouble(0).putDouble(west).putDouble(north).putDouble(0);
    for (int value : new int[] {1, 1, 0, 1, 3072, 0, 1, 25832}) {
      file.putShort((short) value);
    }
    file.put("-9999\0".getBytes(StandardCharsets.US_ASCII));
    file.asFloatBuffer().put(heights);
    Files.write(source.resolve(name), file.array());
  }

  private static void tag(ByteBuffer file, int number, int type, int count, int value) {
    file.putShort((short) number).putShort((short) type).putInt(count).putInt(value);
  }
}
