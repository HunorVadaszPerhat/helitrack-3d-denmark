package dk.helitrack.domain.altimetry;

/**
 * Regular latitude/longitude geoid undulation raster with bilinear interpolation (Sub-Task 2.4.3).
 *
 * <p>Mirrors the sampling semantics of PROJ {@code .gtx} / GeoTIFF geoid grids while remaining pure
 * Java and 100% offline.
 */
public final class GeoidGrid {

  private final double minLat;
  private final double maxLat;
  private final double minLon;
  private final double maxLon;
  private final double stepDeg;
  private final int latCount;
  private final int lonCount;
  private final double[][] values;

  public GeoidGrid(
      double minLat,
      double maxLat,
      double minLon,
      double maxLon,
      double stepDeg,
      double[][] values) {
    if (stepDeg <= 0.0) {
      throw new IllegalArgumentException("stepDeg must be > 0");
    }
    this.minLat = minLat;
    this.maxLat = maxLat;
    this.minLon = minLon;
    this.maxLon = maxLon;
    this.stepDeg = stepDeg;
    this.latCount = values.length;
    this.lonCount = values[0].length;
    this.values = values;
  }

  /** Returns {@code true} if {@code (lat, lon)} lies within this grid's coverage bounds. */
  public boolean contains(double lat, double lon) {
    return lat >= minLat && lat <= maxLat && lon >= minLon && lon <= maxLon;
  }

  /** Bilinearly interpolates geoid undulation (metres) at {@code (lat, lon)} inside bounds. */
  public double interpolate(double lat, double lon) {
    if (!contains(lat, lon)) {
      throw new IllegalArgumentException(
          String.format("Position (%.4f, %.4f) outside geoid grid bounds", lat, lon));
    }

    double latIdx = (lat - minLat) / stepDeg;
    double lonIdx = (lon - minLon) / stepDeg;

    int i0 = Math.min((int) Math.floor(latIdx), latCount - 2);
    int j0 = Math.min((int) Math.floor(lonIdx), lonCount - 2);
    int i1 = i0 + 1;
    int j1 = j0 + 1;

    double fy = latIdx - i0;
    double fx = lonIdx - j0;

    double v00 = values[i0][j0];
    double v01 = values[i0][j1];
    double v10 = values[i1][j0];
    double v11 = values[i1][j1];

    double v0 = v00 + fx * (v01 - v00);
    double v1 = v10 + fx * (v11 - v10);
    return v0 + fy * (v1 - v0);
  }
}
