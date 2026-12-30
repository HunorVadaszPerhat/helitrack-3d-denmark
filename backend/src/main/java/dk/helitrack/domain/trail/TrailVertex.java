package dk.helitrack.domain.trail;

import java.time.Instant;
import java.util.Objects;

/**
 * One 3D WGS-84 vertex along a helicopter flight trail (Sub-Task 2.2.2).
 *
 * <p>Coordinates follow WGS-84 / EPSG:4326 order ({@code longitudeDeg}, {@code latitudeDeg}) with
 * vertical elevation {@code altitudeMetres} interpreted under the parent {@link
 * TrailSegment#verticalReference()}.
 */
public record TrailVertex(
    double longitudeDeg, double latitudeDeg, double altitudeMetres, Instant timestamp) {

  public TrailVertex {
    if (!Double.isFinite(longitudeDeg) || longitudeDeg < -180.0 || longitudeDeg > 180.0) {
      throw new IllegalArgumentException("longitudeDeg out of range [-180, 180]: " + longitudeDeg);
    }
    if (!Double.isFinite(latitudeDeg) || latitudeDeg < -90.0 || latitudeDeg > 90.0) {
      throw new IllegalArgumentException("latitudeDeg out of range [-90, 90]: " + latitudeDeg);
    }
    if (!Double.isFinite(altitudeMetres)) {
      throw new IllegalArgumentException("altitudeMetres must be finite: " + altitudeMetres);
    }
    Objects.requireNonNull(timestamp, "timestamp must not be null");
  }
}
