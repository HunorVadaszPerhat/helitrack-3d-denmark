package dk.helitrack.domain.trail;

import dk.helitrack.domain.model.AltitudeReference;
import dk.helitrack.domain.model.Icao24;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * One continuous 3D flight-leg segment backed by a PostGIS {@code geometry(LineStringZ, 4326)}
 * (Sub-Task 2.2.2, HT-TRL-02).
 *
 * <p>Invariants:
 * <ul>
 *   <li>Contains at least 2 time-ordered vertices (required for a valid PostGIS {@code
 *       LineStringZ}).
 *   <li>No consecutive vertex pair spans a gap longer than the builder's configured {@code maxGap}.
 *   <li>Carries its explicit {@link AltitudeReference} so Z values are never misinterpreted.
 * </ul>
 */
public record TrailSegment(
    Icao24 icao24,
    String sourceId,
    AltitudeReference verticalReference,
    Instant startedAt,
    Instant endedAt,
    List<TrailVertex> vertices) {

  public TrailSegment {
    Objects.requireNonNull(icao24, "icao24 must not be null");
    if (sourceId == null || sourceId.isBlank()) {
      throw new IllegalArgumentException("sourceId must not be blank");
    }
    Objects.requireNonNull(verticalReference, "verticalReference must not be null");
    Objects.requireNonNull(startedAt, "startedAt must not be null");
    Objects.requireNonNull(endedAt, "endedAt must not be null");
    Objects.requireNonNull(vertices, "vertices must not be null");
    if (vertices.size() < 2) {
      throw new IllegalArgumentException(
          "TrailSegment requires at least 2 vertices for LineStringZ, got: " + vertices.size());
    }
    if (endedAt.isBefore(startedAt)) {
      throw new IllegalArgumentException("endedAt must not precede startedAt");
    }
    vertices = List.copyOf(vertices);
  }

  public int pointCount() {
    return vertices.size();
  }
}
