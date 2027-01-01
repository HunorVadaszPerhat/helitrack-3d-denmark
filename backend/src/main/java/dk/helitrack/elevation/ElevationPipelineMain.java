package dk.helitrack.elevation;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Random;

/**
 * Command line of the elevation pipeline (Sub-Task 3.4.1). It runs on its own, outside the backend;
 * see {@code docs/runbooks/elevation-data.md}.
 */
public final class ElevationPipelineMain {

  private static final String USAGE =
      """
      Usage:
        build <directory with GeoTIFF files> <grid directory>
        check <directory with GeoTIFF files> <grid directory> [cells] [seed]""";

  private static final int DEFAULT_CELLS = 1_000;

  private ElevationPipelineMain() {}

  public static void main(String[] args) {
    System.exit(run(args, System.out));
  }

  /** Returns 0 if everything is fine, 1 if something is wrong with the data, 2 for wrong usage. */
  static int run(String[] args, PrintStream out) {
    if (args.length < 3) {
      out.println(USAGE);
      return 2;
    }
    Path source = Path.of(args[1]);
    ElevationPipeline pipeline = new ElevationPipeline(Path.of(args[2]));
    try {
      return switch (args[0]) {
        case "build" -> build(pipeline, source, out);
        case "check" ->
            check(
                pipeline,
                source,
                args.length > 3 ? Integer.parseInt(args[3]) : DEFAULT_CELLS,
                args.length > 4 ? Long.parseLong(args[4]) : new Random().nextLong(),
                out);
        default -> {
          out.println(USAGE);
          yield 2;
        }
      };
    } catch (NumberFormatException ex) {
      out.println(USAGE);
      return 2;
    } catch (IOException ex) {
      out.println("FAILED: " + ex.getMessage());
      return 1;
    }
  }

  private static int build(ElevationPipeline pipeline, Path source, PrintStream out)
      throws IOException {
    long start = System.nanoTime();
    ElevationPipeline.BuildReport report = pipeline.build(source);
    report.problems().forEach(problem -> out.println("PROBLEM: " + problem));
    out.printf(
        Locale.ROOT,
        "%d source files, %d blocks of 10 km written, %d problems, %.1f s%n",
        report.sources(),
        report.blocks(),
        report.problems().size(),
        (System.nanoTime() - start) / 1e9);
    return report.sources() > 0 && report.problems().isEmpty() ? 0 : 1;
  }

  private static int check(
      ElevationPipeline pipeline, Path source, int cells, long seed, PrintStream out)
      throws IOException {
    ElevationPipeline.CheckReport report = pipeline.check(source, cells, new Random(seed));
    report.violations().forEach(violation -> out.println("TOO LOW: " + violation));
    boolean passed = report.violations().isEmpty() && report.cells() == cells;
    out.printf(
        Locale.ROOT,
        "%s: %d of %d cells checked, %d with a source height above the grid, grid at most %.2f m"
            + " above the source (seed %d)%n",
        passed ? "PASSED" : "FAILED",
        report.cells(),
        cells,
        report.violations().size(),
        report.largestMargin(),
        seed);
    return passed ? 0 : 1;
  }
}
