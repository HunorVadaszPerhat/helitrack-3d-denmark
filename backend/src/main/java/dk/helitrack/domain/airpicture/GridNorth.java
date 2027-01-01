package dk.helitrack.domain.airpicture;

/**
 * Angle between true north and the north of the EPSG:25832 map grid (Sub-Task 3.3.2).
 *
 * <p>The grid lines are parallel, the meridians are not. They agree at 9° E only. Over Bornholm the
 * difference is almost 5°, which would turn a 120 kt track into a sideways error of 10 kt.
 */
public final class GridNorth {

  private static final double CENTRAL_MERIDIAN_DEGREES = 9.0;

  private GridNorth() {}

  /** Add to a grid bearing to get the true bearing; subtract to go the other way. */
  public static double convergenceDegrees(double latitudeDegrees, double longitudeDegrees) {
    double east = Math.toRadians(longitudeDegrees - CENTRAL_MERIDIAN_DEGREES);
    return Math.toDegrees(
        Math.atan(Math.tan(east) * Math.sin(Math.toRadians(latitudeDegrees))));
  }
}
