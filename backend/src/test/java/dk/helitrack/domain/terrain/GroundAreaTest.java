package dk.helitrack.domain.terrain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class GroundAreaTest {

  @Test
  @DisplayName("Around one point it is a circle, around two a line with round ends")
  void pointAndLine() {
    GroundArea circle = GroundArea.around(List.of(point(100, 200)), 10);
    assertThat(circle.contains(107, 207)).isTrue();
    assertThat(circle.contains(108, 208)).isFalse();

    GroundArea line = GroundArea.around(List.of(point(0, 0), point(0, 100)), 10);
    assertThat(line.contains(9, 50)).isTrue();
    assertThat(line.contains(-9, 50)).isTrue();
    assertThat(line.contains(0, 109)).isTrue();
    assertThat(line.contains(11, 50)).isFalse();
    assertThat(line.contains(8, 108)).isFalse();
  }

  @Test
  @DisplayName("Agrees with Java's own geometry, for random shapes")
  void sameAsJava() {
    Random random = new Random(9);
    int inside = 0;
    for (int i = 0; i < 300; i++) {
      List<GroundArea.Point> points = new ArrayList<>();
      for (int j = 0; j < 3; j++) {
        points.add(point(random.nextDouble() * 1_000, random.nextDouble() * 1_000));
      }
      double distance = random.nextDouble() * 200;
      Area expected = triangleWithRoundCorners(points, distance);
      // Points on a side or inside must not change the shape.
      points.add(points.getFirst());
      points.add(
          point(
              (points.get(0).east() + points.get(1).east() + points.get(2).east()) / 3,
              (points.get(0).north() + points.get(1).north() + points.get(2).north()) / 3));
      GroundArea area = GroundArea.around(points, distance);
      for (int j = 0; j < 100; j++) {
        double east = random.nextDouble() * 1_400 - 200;
        double north = random.nextDouble() * 1_400 - 200;
        boolean nearTheEdge =
            !expected.contains(east - 1, north - 1, 2, 2)
                && expected.intersects(east - 1, north - 1, 2, 2);
        if (!nearTheEdge) {
          assertThat(area.contains(east, north)).isEqualTo(expected.contains(east, north));
          inside += area.contains(east, north) ? 1 : 0;
        }
      }
    }
    assertThat(inside).isBetween(2_000, 28_000); // Both answers have been tested.
  }

  @Test
  @DisplayName("No points or an impossible distance are refused")
  void refuses() {
    assertThatThrownBy(() -> GroundArea.around(List.of(), 1))
        .isInstanceOf(IllegalArgumentException.class);
    for (double distance : new double[] {-1, Double.NaN, Double.POSITIVE_INFINITY}) {
      assertThatThrownBy(() -> GroundArea.around(List.of(point(0, 0)), distance))
          .isInstanceOf(IllegalArgumentException.class);
    }
  }

  private static GroundArea.Point point(double east, double north) {
    return new GroundArea.Point(east, north);
  }

  private static Area triangleWithRoundCorners(List<GroundArea.Point> corners, double distance) {
    Area area = new Area(polygon(corners));
    for (int i = 0; i < 3; i++) {
      GroundArea.Point from = corners.get(i);
      GroundArea.Point to = corners.get((i + 1) % 3);
      double length = Math.hypot(to.east() - from.east(), to.north() - from.north());
      double east = (to.north() - from.north()) / length * distance;
      double north = -(to.east() - from.east()) / length * distance;
      area.add(
          new Area(
              new Ellipse2D.Double(
                  from.east() - distance, from.north() - distance, 2 * distance, 2 * distance)));
      area.add(
          new Area(
              polygon(
                  List.of(
                      point(from.east() + east, from.north() + north),
                      point(to.east() + east, to.north() + north),
                      point(to.east() - east, to.north() - north),
                      point(from.east() - east, from.north() - north)))));
    }
    return area;
  }

  private static Path2D polygon(List<GroundArea.Point> corners) {
    Path2D path = new Path2D.Double();
    path.moveTo(corners.getFirst().east(), corners.getFirst().north());
    corners.stream().skip(1).forEach(corner -> path.lineTo(corner.east(), corner.north()));
    path.closePath();
    return path;
  }
}
