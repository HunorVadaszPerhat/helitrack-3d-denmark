package dk.helitrack.adapter.in.opensky;

import dk.helitrack.domain.model.Wgs84Position;

/**
 * Validated WGS-84 geographic bounding box for OpenSky {@code /states/all} queries (Sub-Task
 * 1.3.2).
 *
 * <p>The default Danish box ({@code 54.5°–57.8° N, 7.8°–15.3° E}) spans {@code 24.75} square
 * degrees—just inside OpenSky's 25-square-degree threshold so every poll costs 1 API credit.
 */
public record GeoBoundingBox(
    double minLatitude, double maxLatitude, double minLongitude, double maxLongitude) {

  /** Default Danish airspace box from Jutland to Bornholm (24.75 sq deg -> 1 OpenSky credit). */
  public static final GeoBoundingBox DENMARK = new GeoBoundingBox(54.5, 57.8, 7.8, 15.3);

  public GeoBoundingBox {
    if (!Double.isFinite(minLatitude)
        || !Double.isFinite(maxLatitude)
        || minLatitude < Wgs84Position.MIN_LATITUDE
        || maxLatitude > Wgs84Position.MAX_LATITUDE
        || minLatitude >= maxLatitude) {
      throw new IllegalArgumentException(
          String.format(
              "Invalid latitude bounds [min=%.4f, max=%.4f]; require -90 <= min < max <= 90",
              minLatitude, maxLatitude));
    }
    if (!Double.isFinite(minLongitude)
        || !Double.isFinite(maxLongitude)
        || minLongitude < Wgs84Position.MIN_LONGITUDE
        || maxLongitude > Wgs84Position.MAX_LONGITUDE
        || minLongitude >= maxLongitude) {
      throw new IllegalArgumentException(
          String.format(
              "Invalid longitude bounds [min=%.4f, max=%.4f]; require -180 <= min < max <= 180",
              minLongitude, maxLongitude));
    }
  }

  /** Returns box area in square degrees, used by OpenSky to meter API credit cost. */
  public double areaSquareDegrees() {
    return (maxLatitude - minLatitude) * (maxLongitude - minLongitude);
  }

  /** Returns the documented OpenSky REST API credit cost per {@code /states/all} request. */
  public int estimatedOpenSkyCredits() {
    double area = areaSquareDegrees();
    if (area <= 25.0) {
      return 1;
    }
    if (area <= 100.0) {
      return 2;
    }
    if (area <= 400.0) {
      return 3;
    }
    return 4;
  }
}
