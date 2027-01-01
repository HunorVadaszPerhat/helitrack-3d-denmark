package dk.helitrack.domain.terrain;

import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Terrain in memory, for fast searches of the highest ground (Sub-Task 3.4.2).
 *
 * <p>Besides the cells of 10 m it knows the highest of them in each square of 100 m and of 1 km. A
 * search goes from the large squares to the small ones, always to the highest first. Once it has
 * found ground at least as high as a whole square, it need not look inside that square. The result
 * is the same as if it had looked at every cell.
 *
 * <p>Safe for use by several threads, as long as nobody changes the blocks.
 */
public final class TerrainGrid {

  /** Each square is divided into 10 by 10 smaller ones. */
  private static final int SPLIT = 10;

  /** Index of the level of single cells; level 0 has the squares of 1 km. */
  private static final int CELL_LEVEL = 2;

  /** Squares along one side of a block, and the length of their sides in metres. */
  private static final int[] SQUARES = {10, 100, 1_000};

  private static final int[] METRES = {1_000, 100, 10};

  /** Highest ground that was found, in metres, and the centre of its cell. */
  public record Peak(double heightMetres, double eastMetres, double northMetres) {}

  /**
   * Result of a search.
   *
   * @param highest empty if no height is known anywhere in the area
   * @param complete false if the height is unknown somewhere in the area. There may then be higher
   *     ground than {@code highest}.
   */
  public record Ground(Optional<Peak> highest, boolean complete) {}

  /**
   * What is known about a block.
   *
   * @param highest for each level above the cells, the highest cell in each square
   * @param complete for each level above the cells, whether all cells of each square are known
   */
  private record Region(TerrainBlock block, short[][] highest, boolean[][] complete) {
    short highest(int level, int column, int row) {
      return level == CELL_LEVEL
          ? block.decimetres(column, row)
          : highest[level][row * SQUARES[level] + column];
    }

    boolean complete(int level, int column, int row) {
      return level == CELL_LEVEL
          ? block.decimetres(column, row) != TerrainBlock.UNKNOWN
          : complete[level][row * SQUARES[level] + column];
    }
  }

  /** Stands for every block that we do not have. */
  private static final Region NOTHING = summarise(new TerrainBlock(new TerrainBlock.Key(0, 0)));

  private final Map<TerrainBlock.Key, Region> regions = new HashMap<>();

  public TerrainGrid(Collection<TerrainBlock> blocks) {
    for (TerrainBlock block : blocks) {
      if (regions.put(block.key(), summarise(block)) != null) {
        throw new IllegalArgumentException("There are two blocks " + block.key());
      }
    }
  }

  private static Region summarise(TerrainBlock block) {
    short[][] highest = new short[CELL_LEVEL][];
    boolean[][] complete = new boolean[CELL_LEVEL][];
    Region region = new Region(block, highest, complete);
    for (int level = CELL_LEVEL - 1; level >= 0; level--) {
      int squares = SQUARES[level];
      highest[level] = new short[squares * squares];
      complete[level] = new boolean[squares * squares];
      Arrays.fill(highest[level], TerrainBlock.UNKNOWN);
      Arrays.fill(complete[level], true);
      for (int row = 0; row < squares * SPLIT; row++) {
        for (int column = 0; column < squares * SPLIT; column++) {
          int square = row / SPLIT * squares + column / SPLIT;
          highest[level][square] =
              (short) Math.max(highest[level][square], region.highest(level + 1, column, row));
          complete[level][square] &= region.complete(level + 1, column, row);
        }
      }
    }
    return region;
  }

  /** True if no terrain is loaded, so that every height is unknown. */
  public boolean isEmpty() {
    return regions.isEmpty();
  }

  /** Finds the highest cell of which any part lies in the area. */
  public Ground highestIn(GroundArea area) {
    Search search = new Search(area);
    TerrainBlock.Key southWest = TerrainBlock.Key.at(search.west, search.south);
    TerrainBlock.Key northEast = TerrainBlock.Key.at(search.east, search.north);
    for (int north = southWest.north(); north <= northEast.north(); north++) {
      for (int east = southWest.east(); east <= northEast.east(); east++) {
        TerrainBlock.Key key = new TerrainBlock.Key(east, north);
        Region region = regions.getOrDefault(key, NOTHING);
        search.enter(region, key);
        search.findHighest(0, 0, 0);
        if (search.complete) {
          search.findUnknown(0, 0, 0);
        }
      }
    }
    return search.result();
  }

  /** One search. Squares are counted from the south-western corner of the current block. */
  private static final class Search {
    private final GroundArea area;
    private final double west;
    private final double east;
    private final double south;
    private final double north;

    private Region region;
    private double blockWest;
    private double blockSouth;

    private boolean complete = true;
    private short highest = TerrainBlock.UNKNOWN;
    private double highestEast;
    private double highestNorth;

    Search(GroundArea area) {
      this.area = area;
      // A cell at the edge counts if it may touch the area, so the box has to be a cell larger.
      west = area.west() - TerrainBlock.CELL_METRES;
      east = area.east() + TerrainBlock.CELL_METRES;
      south = area.south() - TerrainBlock.CELL_METRES;
      north = area.north() + TerrainBlock.CELL_METRES;
    }

    void enter(Region region, TerrainBlock.Key key) {
      this.region = region;
      blockWest = key.westMetres();
      blockSouth = key.southMetres();
    }

    Ground result() {
      return new Ground(
          highest == TerrainBlock.UNKNOWN
              ? Optional.empty()
              : Optional.of(new Peak(highest / 10.0, highestEast, highestNorth)),
          complete);
    }

    /** Looks at the 10 by 10 squares of a level that begin at the given ones. */
    void findHighest(int level, int firstColumn, int firstRow) {
      int metres = METRES[level];
      int fromColumn = from(west - blockWest, metres, firstColumn);
      int toColumn = to(east - blockWest, metres, firstColumn);
      int fromRow = from(south - blockSouth, metres, firstRow);
      int toRow = to(north - blockSouth, metres, firstRow);

      // Higher squares that touch the area, as one number each: first the height, then the place.
      long[] squares = new long[SPLIT * SPLIT];
      int count = 0;
      for (int row = fromRow; row <= toRow; row++) {
        for (int column = fromColumn; column <= toColumn; column++) {
          short height = region.highest(level, column, row);
          if (height > highest && mayTouch(level, column, row)) {
            if (level == CELL_LEVEL) {
              highest = height;
              highestEast = centre(blockWest, column, metres);
              highestNorth = centre(blockSouth, row, metres);
            } else {
              squares[count++] = (long) height << 32 | (long) row * SQUARES[level] + column;
            }
          }
        }
      }
      Arrays.sort(squares, 0, count);
      for (int i = count - 1; i >= 0 && (short) (squares[i] >> 32) > highest; i--) {
        int square = (int) squares[i];
        findHighest(
            level + 1, square % SQUARES[level] * SPLIT, square / SQUARES[level] * SPLIT);
      }
    }

    /** Sets {@link #complete} to false if it finds a cell without a height. */
    void findUnknown(int level, int firstColumn, int firstRow) {
      int metres = METRES[level];
      int toRow = to(north - blockSouth, metres, firstRow);
      int toColumn = to(east - blockWest, metres, firstColumn);
      for (int row = from(south - blockSouth, metres, firstRow); row <= toRow; row++) {
        for (int column = from(west - blockWest, metres, firstColumn);
            column <= toColumn;
            column++) {
          if (region.complete(level, column, row) || !mayTouch(level, column, row)) {
            continue;
          }
          if (level == CELL_LEVEL) {
            complete = false;
          } else {
            findUnknown(level + 1, column * SPLIT, row * SPLIT);
          }
          if (!complete) {
            return;
          }
        }
      }
    }

    private boolean mayTouch(int level, int column, int row) {
      int metres = METRES[level];
      return area.mayTouch(
          centre(blockWest, column, metres), centre(blockSouth, row, metres), metres);
    }

    private static double centre(double start, int number, int metres) {
      return start + (number + 0.5) * metres;
    }

    private static int from(double edge, int metres, int first) {
      return Math.max(first, (int) Math.floor(edge / metres));
    }

    private static int to(double edge, int metres, int first) {
      return Math.min(first + SPLIT - 1, (int) Math.floor(edge / metres));
    }
  }
}
