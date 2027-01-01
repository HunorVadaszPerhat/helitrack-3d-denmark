package dk.helitrack.domain.terrain;

import java.util.Arrays;
import java.util.OptionalDouble;

/**
 * Highest ground in each 10 m cell of a square of 10 by 10 km (Sub-Task 3.4.1, {@code HT-TWS-02}).
 *
 * <p>Positions are ETRS89 / UTM zone 32N, heights are DVR90, both in metres. A cell can only be
 * raised, never lowered, so the order in which heights arrive does not matter, and adding the same
 * ones again changes nothing.
 *
 * <p>Heights are kept in decimetres to save memory and are always rounded up. Rounding to the
 * nearest would put half of all cells below the real ground.
 */
public final class TerrainBlock {

  public static final int CELL_METRES = 10;
  public static final int CELLS = 1_000;
  public static final int SIZE_METRES = CELLS * CELL_METRES;

  /** Anything outside is not a height in Denmark, but a mistake in the data. */
  public static final double MIN_HEIGHT = -100;

  public static final double MAX_HEIGHT = 1_000;

  /** No height is known. This is not the same as 0 m, which is the sea. */
  static final short UNKNOWN = Short.MIN_VALUE;

  /**
   * Name of a block.
   *
   * @param east easting of its western edge, in units of 10 km
   * @param north northing of its southern edge, in units of 10 km
   */
  public record Key(int east, int north) {
    public static Key at(double eastMetres, double northMetres) {
      return new Key(
          (int) Math.floor(eastMetres / SIZE_METRES), (int) Math.floor(northMetres / SIZE_METRES));
    }

    public double westMetres() {
      return (double) east * SIZE_METRES;
    }

    public double southMetres() {
      return (double) north * SIZE_METRES;
    }
  }

  private final Key key;

  /** Row by row from the south, each row from the west. */
  private final short[] decimetres;

  public TerrainBlock(Key key) {
    this(key, new short[CELLS * CELLS]);
    Arrays.fill(decimetres, UNKNOWN);
  }

  private TerrainBlock(Key key, short[] decimetres) {
    this.key = key;
    this.decimetres = decimetres;
  }

  /** Recreates a block from what {@link #toDecimetres()} returned. */
  public static TerrainBlock fromDecimetres(Key key, short[] decimetres) {
    if (decimetres.length != CELLS * CELLS) {
      throw new IllegalArgumentException("wrong number of cells: " + decimetres.length);
    }
    return new TerrainBlock(key, decimetres.clone());
  }

  public short[] toDecimetres() {
    return decimetres.clone();
  }

  public Key key() {
    return key;
  }

  /**
   * Raises a cell to the given height if it is lower.
   *
   * @param column counted from the western edge
   * @param row counted from the southern edge
   */
  public void raise(int column, int row, double heightMetres) {
    if (!(heightMetres >= MIN_HEIGHT && heightMetres <= MAX_HEIGHT)) {
      throw new IllegalArgumentException("not a height in Denmark: " + heightMetres + " m");
    }
    short rounded = (short) Math.ceil(heightMetres * 10);
    int index = index(column, row);
    if (rounded > decimetres[index]) {
      decimetres[index] = rounded;
    }
  }

  /** Raises every cell to the height that it has in the other block. */
  public void raiseTo(TerrainBlock other) {
    if (!key.equals(other.key)) {
      throw new IllegalArgumentException(key + " is not " + other.key);
    }
    for (int i = 0; i < decimetres.length; i++) {
      decimetres[i] = (short) Math.max(decimetres[i], other.decimetres[i]);
    }
  }

  /** Highest ground in a cell in metres, or empty if unknown. */
  public OptionalDouble highestMetres(int column, int row) {
    short value = decimetres[index(column, row)];
    return value == UNKNOWN ? OptionalDouble.empty() : OptionalDouble.of(value / 10.0);
  }

  /** The stored height of a cell, or {@link #UNKNOWN}. */
  short decimetres(int column, int row) {
    return decimetres[row * CELLS + column];
  }

  public int knownCells() {
    int known = 0;
    for (short value : decimetres) {
      if (value != UNKNOWN) {
        known++;
      }
    }
    return known;
  }

  private static int index(int column, int row) {
    if (column < 0 || column >= CELLS || row < 0 || row >= CELLS) {
      throw new IndexOutOfBoundsException("cell " + column + ", " + row);
    }
    return row * CELLS + column;
  }
}
