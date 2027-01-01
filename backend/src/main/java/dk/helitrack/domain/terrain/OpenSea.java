package dk.helitrack.domain.terrain;

/**
 * The part of the North Sea where there is certainly no land (Sub-Task 3.4.4).
 *
 * <p>The terrain grid cannot say that: to it, the sea is a place of unknown height. A box west of
 * Jutland is enough, because all Danish platforms and the wind farms of Horns Rev lie in it. Closer
 * to a coast than 5 km, and in other Danish waters, nothing is assumed.
 */
final class OpenSea {

  // UTM zone 32N. The nearest land is Blåvandshuk, at 441 km east.
  private static final double WEST = 110_000;
  private static final double EAST = 435_000;
  private static final double SOUTH = 6_090_000;
  private static final double NORTH = 6_370_000;

  private OpenSea() {}

  static boolean contains(double east, double north) {
    return east >= WEST && east <= EAST && north >= SOUTH && north <= NORTH;
  }

  /** True if all of the area is sea. */
  static boolean contains(GroundArea area) {
    return contains(area.west(), area.south()) && contains(area.east(), area.north());
  }
}
