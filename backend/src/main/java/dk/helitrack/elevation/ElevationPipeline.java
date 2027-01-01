package dk.helitrack.elevation;

import dk.helitrack.adapter.out.terrain.TerrainBlockFiles;
import dk.helitrack.domain.terrain.TerrainBlock;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.TreeMap;
import java.util.random.RandomGenerator;
import java.util.stream.Stream;

/**
 * Reduces a fine elevation model to the 10 m grid that terrain warnings use (Sub-Task 3.4.1).
 *
 * <p>Each cell keeps the highest source height inside it. The usual average would cut off hilltops,
 * and an aircraft does not hit the average.
 */
final class ElevationPipeline {

  /**
   * Edges that should lie on the edge of a cell may miss it by a rounding error. Without this
   * tolerance, in parts of a source pixel, a pixel would also raise the cell next door.
   */
  private static final double EDGE_TOLERANCE = 1e-3;

  /** Result of a build, with the reason for every source that was left out. */
  record BuildReport(int sources, int blocks, List<String> problems) {}

  /**
   * Result of a check.
   *
   * @param cells number of cells that were compared
   * @param violations cells in which the source is higher than the grid, or the grid knows nothing
   * @param largestMargin how far the grid is above the source at most, in metres
   */
  record CheckReport(int cells, List<String> violations, double largestMargin) {}

  /** What one source adds to a block, or the reason why it adds nothing. */
  private record Part(TerrainBlock block, String problem) {}

  private final TerrainBlockFiles grid;

  ElevationPipeline(Path gridDirectory) {
    this.grid = new TerrainBlockFiles(gridDirectory);
  }

  /**
   * Adds all GeoTIFF files in a directory to the grid. What is in the grid already stays, so a
   * country can be built in parts.
   *
   * <p>A file that cannot be read is reported and left out. Its cells then stay unknown, and never
   * get a height that is too low.
   */
  BuildReport build(Path sourceDirectory) throws IOException {
    List<String> problems = new ArrayList<>();
    Map<TerrainBlock.Key, List<GeoTiff>> sourcesByBlock = new HashMap<>();
    List<Path> files = sourceFiles(sourceDirectory);
    for (Path file : files) {
      try {
        GeoTiff source = GeoTiff.open(file);
        for (TerrainBlock.Key key : blocksUnder(source)) {
          sourcesByBlock.computeIfAbsent(key, k -> new ArrayList<>()).add(source);
        }
      } catch (IOException ex) {
        problems.add(ex.getMessage());
      }
    }

    int saved = 0;
    for (var entry : sourcesByBlock.entrySet()) {
      TerrainBlock block =
          grid.load(entry.getKey()).orElseGet(() -> new TerrainBlock(entry.getKey()));
      // Each source fills a block of its own, so that one with a mistake leaves no trace.
      List<Part> parts =
          entry.getValue().parallelStream()
              .map(source -> reduce(source, entry.getKey()))
              .toList();
      boolean changed = false;
      for (Part part : parts) {
        if (part.problem() == null) {
          block.raiseTo(part.block());
          changed = true;
        } else {
          problems.add(part.problem());
        }
      }
      if (changed) {
        grid.save(block);
        saved++;
      }
    }
    return new BuildReport(files.size(), saved, problems.stream().distinct().sorted().toList());
  }

  private static Part reduce(GeoTiff source, TerrainBlock.Key key) {
    try {
      TerrainBlock block = new TerrainBlock(key);
      addTo(block, source, source.readHeights());
      return new Part(block, null);
    } catch (IOException ex) {
      return new Part(null, ex.getMessage());
    } catch (IllegalArgumentException ex) {
      return new Part(null, source.file() + ": " + ex.getMessage());
    }
  }

  /** Raises every cell of the block that a source pixel touches. */
  private static void addTo(TerrainBlock block, GeoTiff source, float[] heights) {
    double west = source.west() - block.key().westMetres();
    double north = source.north() - block.key().southMetres();
    for (int y = 0; y < source.height(); y++) {
      double top = north - (y + EDGE_TOLERANCE) * source.pixelHeight();
      double bottom = north - (y + 1 - EDGE_TOLERANCE) * source.pixelHeight();
      int firstRow = Math.max(0, cell(bottom));
      int lastRow = Math.min(TerrainBlock.CELLS - 1, cell(top));
      if (firstRow > lastRow) {
        continue;
      }
      for (int x = 0; x < source.width(); x++) {
        float height = heights[y * source.width() + x];
        if (Float.isNaN(height)) {
          continue;
        }
        int firstColumn =
            Math.max(0, cell(west + (x + EDGE_TOLERANCE) * source.pixelWidth()));
        int lastColumn =
            Math.min(
                TerrainBlock.CELLS - 1,
                cell(west + (x + 1 - EDGE_TOLERANCE) * source.pixelWidth()));
        for (int row = firstRow; row <= lastRow; row++) {
          for (int column = firstColumn; column <= lastColumn; column++) {
            block.raise(column, row, height);
          }
        }
      }
    }
  }

  private static int cell(double metres) {
    return (int) Math.floor(metres / TerrainBlock.CELL_METRES);
  }

  private static List<TerrainBlock.Key> blocksUnder(GeoTiff source) {
    double marginEast = EDGE_TOLERANCE * source.pixelWidth();
    double marginNorth = EDGE_TOLERANCE * source.pixelHeight();
    TerrainBlock.Key southWest =
        TerrainBlock.Key.at(
            source.west() + marginEast,
            source.north() - source.height() * source.pixelHeight() + marginNorth);
    TerrainBlock.Key northEast =
        TerrainBlock.Key.at(
            source.west() + source.width() * source.pixelWidth() - marginEast,
            source.north() - marginNorth);
    List<TerrainBlock.Key> keys = new ArrayList<>();
    for (int north = southWest.north(); north <= northEast.north(); north++) {
      for (int east = southWest.east(); east <= northEast.east(); east++) {
        keys.add(new TerrainBlock.Key(east, north));
      }
    }
    return keys;
  }

  /**
   * Compares random cells with the source, {@code HT-TWS-02}. To find mistakes of the reduction it
   * goes the other way: from a cell to the source pixels whose centres lie in it.
   *
   * <p>Cells in which the source has no height at all are skipped and replaced by others.
   */
  CheckReport check(Path sourceDirectory, int wantedCells, RandomGenerator random)
      throws IOException {
    List<Path> files = sourceFiles(sourceDirectory);
    if (files.isEmpty()) {
      throw new IOException("No GeoTIFF files in " + sourceDirectory);
    }
    List<String> violations = new ArrayList<>();
    double largestMargin = 0;
    int checked = 0;
    // Several rounds, because some of the chosen cells may have no height.
    for (int round = 0; round < 20 && checked < wantedCells; round++) {
      Map<Path, Integer> cellsByFile = new TreeMap<>();
      for (int i = checked; i < wantedCells; i++) {
        cellsByFile.merge(files.get(random.nextInt(files.size())), 1, Integer::sum);
      }
      for (var entry : cellsByFile.entrySet()) {
        GeoTiff source = GeoTiff.open(entry.getKey());
        float[] heights = source.readHeights();
        Map<TerrainBlock.Key, Optional<TerrainBlock>> blocks = new HashMap<>();
        for (int i = 0; i < entry.getValue(); i++) {
          double east =
              source.west() + random.nextDouble() * source.width() * source.pixelWidth();
          double north =
              source.north() - random.nextDouble() * source.height() * source.pixelHeight();
          double cellWest = Math.floor(east / TerrainBlock.CELL_METRES) * TerrainBlock.CELL_METRES;
          double cellSouth =
              Math.floor(north / TerrainBlock.CELL_METRES) * TerrainBlock.CELL_METRES;
          OptionalDouble highest = highestInside(source, heights, cellWest, cellSouth);
          if (highest.isEmpty()) {
            continue;
          }
          checked++;
          TerrainBlock.Key key = TerrainBlock.Key.at(cellWest, cellSouth);
          if (!blocks.containsKey(key)) {
            blocks.put(key, grid.load(key));
          }
          int column = cell(cellWest - key.westMetres());
          int row = cell(cellSouth - key.southMetres());
          OptionalDouble kept =
              blocks
                  .get(key)
                  .map(block -> block.highestMetres(column, row))
                  .orElse(OptionalDouble.empty());
          if (kept.isEmpty() || kept.getAsDouble() < highest.getAsDouble()) {
            violations.add(
                String.format(
                    Locale.ROOT,
                    "cell at E %.0f, N %.0f: source %.3f m, grid %s",
                    cellWest,
                    cellSouth,
                    highest.getAsDouble(),
                    kept.isEmpty() ? "unknown" : kept.getAsDouble() + " m"));
          } else {
            largestMargin = Math.max(largestMargin, kept.getAsDouble() - highest.getAsDouble());
          }
        }
      }
    }
    return new CheckReport(checked, violations, largestMargin);
  }

  private static OptionalDouble highestInside(
      GeoTiff source, float[] heights, double cellWest, double cellSouth) {
    double highest = Double.NEGATIVE_INFINITY;
    int firstX = (int) Math.floor((cellWest - source.west()) / source.pixelWidth()) - 1;
    int firstY =
        (int)
                Math.floor(
                    (source.north() - cellSouth - TerrainBlock.CELL_METRES) / source.pixelHeight())
            - 1;
    int spanX = (int) Math.ceil(TerrainBlock.CELL_METRES / source.pixelWidth()) + 2;
    int spanY = (int) Math.ceil(TerrainBlock.CELL_METRES / source.pixelHeight()) + 2;
    for (int y = Math.max(0, firstY); y <= Math.min(source.height() - 1, firstY + spanY); y++) {
      double north = source.north() - (y + 0.5) * source.pixelHeight();
      if (north < cellSouth || north >= cellSouth + TerrainBlock.CELL_METRES) {
        continue;
      }
      for (int x = Math.max(0, firstX); x <= Math.min(source.width() - 1, firstX + spanX); x++) {
        double east = source.west() + (x + 0.5) * source.pixelWidth();
        float height = heights[y * source.width() + x];
        if (east >= cellWest
            && east < cellWest + TerrainBlock.CELL_METRES
            && !Float.isNaN(height)) {
          highest = Math.max(highest, height);
        }
      }
    }
    return highest == Double.NEGATIVE_INFINITY
        ? OptionalDouble.empty()
        : OptionalDouble.of(highest);
  }

  private static List<Path> sourceFiles(Path directory) throws IOException {
    try (Stream<Path> files = Files.walk(directory)) {
      return files
          .filter(
              file -> {
                String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
                return name.endsWith(".tif") || name.endsWith(".tiff");
              })
          .sorted()
          .toList();
    }
  }
}
