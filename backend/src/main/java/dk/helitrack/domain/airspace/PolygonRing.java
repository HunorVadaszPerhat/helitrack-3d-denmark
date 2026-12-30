package dk.helitrack.domain.airspace;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Closed WGS-84 exterior polygon ring for an airspace volume (Sub-Task 2.5.1).
 *
 * <p>Pure-Java domain value object with zero JTS/Hibernate dependencies (ArchUnit compliant).
 */
public record PolygonRing(List<Vertex> vertices) {

  public record Vertex(double latitude, double longitude) {
    public Vertex {
      if (!Double.isFinite(latitude) || latitude < -90.0 || latitude > 90.0) {
        throw new IllegalArgumentException("latitude out of range: " + latitude);
      }
      if (!Double.isFinite(longitude) || longitude < -180.0 || longitude > 180.0) {
        throw new IllegalArgumentException("longitude out of range: " + longitude);
      }
    }
  }

  public PolygonRing {
    Objects.requireNonNull(vertices, "vertices must not be null");
    vertices = List.copyOf(vertices);
    if (vertices.size() < 4) {
      throw new IllegalArgumentException(
          "Polygon ring must contain at least 4 vertices (closed), got " + vertices.size());
    }
    Vertex first = vertices.getFirst();
    Vertex last = vertices.getLast();
    if (Double.compare(first.latitude(), last.latitude()) != 0
        || Double.compare(first.longitude(), last.longitude()) != 0) {
      throw new IllegalArgumentException("Polygon ring must be closed (first vertex == last vertex)");
    }
  }

  /** Serializes this polygon as OGC Well-Known Text in PostGIS (lon lat) axis order. */
  public String toWkt() {
    String coords =
        vertices.stream()
            .map(v -> String.format(Locale.ROOT, "%.6f %.6f", v.longitude(), v.latitude()))
            .collect(Collectors.joining(", "));
    return "POLYGON((" + coords + "))";
  }
}
