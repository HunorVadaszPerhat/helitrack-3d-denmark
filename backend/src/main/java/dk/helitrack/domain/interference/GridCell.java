package dk.helitrack.domain.interference;

import dk.helitrack.domain.model.Wgs84Position;

/**
 * One cell of the grid on which interference is counted (Sub-Task 3.3.4): 0.25° by 0.5°, which is
 * about 28 by 32 km in Denmark.
 *
 * @param row counted from the equator, positive to the north
 * @param column counted from Greenwich, positive to the east
 */
public record GridCell(int row, int column) {

  private static final double HEIGHT_DEGREES = 0.25;
  private static final double WIDTH_DEGREES = 0.5;

  public static GridCell of(Wgs84Position position) {
    return new GridCell(
        (int) Math.floor(position.latitudeDegrees() / HEIGHT_DEGREES),
        (int) Math.floor(position.longitudeDegrees() / WIDTH_DEGREES));
  }

  /** True for the cell itself and the eight cells around it. */
  boolean isNextTo(GridCell other) {
    return Math.abs(row - other.row) <= 1 && Math.abs(column - other.column) <= 1;
  }

  public double south() {
    return row * HEIGHT_DEGREES;
  }

  public double north() {
    return (row + 1) * HEIGHT_DEGREES;
  }

  public double west() {
    return column * WIDTH_DEGREES;
  }

  public double east() {
    return (column + 1) * WIDTH_DEGREES;
  }
}
