package dk.helitrack.domain.terrain;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * All ground within a distance of a convex shape (Sub-Task 3.4.2). The shape may also be a line or
 * a single point.
 *
 * <p>Coordinates are ETRS89 / UTM zone 32N in metres.
 */
public final class GroundArea {

  public record Point(double east, double north) {}

  /** Corners, counter-clockwise. */
  private final Point[] corners;

  private final Edge[] edges;
  private final double distance;

  private GroundArea(Point[] corners, double distance) {
    this.corners = corners;
    this.edges = new Edge[corners.length];
    for (int i = 0; i < corners.length; i++) {
      edges[i] = Edge.between(corners[i], corners[(i + 1) % corners.length]);
    }
    this.distance = distance;
  }

  /** Everything within {@code distance} metres of the smallest convex shape around the points. */
  public static GroundArea around(List<Point> points, double distance) {
    if (points.isEmpty() || !(distance >= 0) || Double.isInfinite(distance)) {
      throw new IllegalArgumentException(points.size() + " points, distance " + distance);
    }
    return new GroundArea(convexHull(points), distance);
  }

  public boolean contains(double east, double north) {
    return isWithin(east, north, distance);
  }

  /**
   * True if any part of a square lies in the area. Near the edge it may also be true for a square
   * just outside, but it is never false for one inside.
   */
  boolean mayTouch(double centreEast, double centreNorth, double side) {
    return isWithin(centreEast, centreNorth, distance + side * Math.sqrt(0.5));
  }

  /** True if any part of a circle lies in the area. */
  boolean reaches(double centreEast, double centreNorth, double radius) {
    return isWithin(centreEast, centreNorth, distance + radius);
  }

  double west() {
    return Arrays.stream(corners).mapToDouble(Point::east).min().orElseThrow() - distance;
  }

  double east() {
    return Arrays.stream(corners).mapToDouble(Point::east).max().orElseThrow() + distance;
  }

  double south() {
    return Arrays.stream(corners).mapToDouble(Point::north).min().orElseThrow() - distance;
  }

  double north() {
    return Arrays.stream(corners).mapToDouble(Point::north).max().orElseThrow() + distance;
  }

  private boolean isWithin(double east, double north, double limit) {
    boolean inside = corners.length > 2;
    for (Edge edge : edges) {
      double outside = edge.outside(east, north);
      if (outside > limit) {
        return false; // Too far from this edge means too far from the whole shape.
      }
      inside &= outside <= 0;
    }
    if (inside) {
      return true;
    }
    for (Edge edge : edges) {
      if (edge.squaredDistance(east, north) <= limit * limit) {
        return true;
      }
    }
    return false;
  }

  /**
   * One side of the shape. The direction is counter-clockwise and has length 1, or is zero if the
   * shape is a single point.
   */
  private record Edge(
      double fromEast, double fromNorth, double eastward, double northward, double length) {

    static Edge between(Point from, Point to) {
      double length = Math.hypot(to.east - from.east, to.north - from.north);
      double scale = length == 0 ? 0 : 1 / length;
      return new Edge(
          from.east,
          from.north,
          (to.east - from.east) * scale,
          (to.north - from.north) * scale,
          length);
    }

    /** Distance from the line through this edge, positive on its outer side. */
    double outside(double east, double north) {
      return (east - fromEast) * northward - (north - fromNorth) * eastward;
    }

    double squaredDistance(double east, double north) {
      double pointEast = east - fromEast;
      double pointNorth = north - fromNorth;
      double along = Math.clamp(pointEast * eastward + pointNorth * northward, 0, length);
      double missEast = pointEast - along * eastward;
      double missNorth = pointNorth - along * northward;
      return missEast * missEast + missNorth * missNorth;
    }
  }

  /** Andrew's monotone chain: the lower edge from west to east, then the upper edge back. */
  private static Point[] convexHull(List<Point> points) {
    Point[] sorted =
        points.stream()
            .distinct()
            .sorted(Comparator.comparingDouble(Point::east).thenComparingDouble(Point::north))
            .toArray(Point[]::new);
    int count = sorted.length;
    if (count < 3) {
      return sorted;
    }
    Point[] hull = new Point[2 * count];
    int size = 0;
    for (int i = 0; i < count; i++) {
      while (size >= 2 && !turnsLeft(hull[size - 2], hull[size - 1], sorted[i])) {
        size--;
      }
      hull[size++] = sorted[i];
    }
    int lower = size + 1;
    for (int i = count - 2; i >= 0; i--) {
      while (size >= lower && !turnsLeft(hull[size - 2], hull[size - 1], sorted[i])) {
        size--;
      }
      hull[size++] = sorted[i];
    }
    return Arrays.copyOf(hull, size - 1); // The first point closes the shape and is there twice.
  }

  private static boolean turnsLeft(Point a, Point b, Point c) {
    return (b.east - a.east) * (c.north - a.north) - (b.north - a.north) * (c.east - a.east) > 0;
  }
}
