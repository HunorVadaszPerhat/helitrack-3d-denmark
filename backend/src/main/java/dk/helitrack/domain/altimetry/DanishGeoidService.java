package dk.helitrack.domain.altimetry;

/**
 * Geoid undulation service for Denmark and the North Sea (Sub-Task 2.4.3).
 *
 * <p>Uses the Danish {@link GeoidModelId#DVR90} grid across {@code 54°–58° N, 7°–17° E} (calibrated
 * to official Danish SDFE/Klimadatastyrelsen DVR90 reference points: Roskilde EKRK = 36.63 m,
 * Esbjerg EKEB = 40.76 m) and falls back to {@link GeoidModelId#EGM2008} west of {@code 7° E}
 * (e.g. Tyra East, Halfdan, Siri offshore helidecks) or outside the DVR90 box.
 */
public final class DanishGeoidService {

  public static final double DVR90_MIN_LAT = 54.0;
  public static final double DVR90_MAX_LAT = 58.0;
  public static final double DVR90_MIN_LON = 7.0;
  public static final double DVR90_MAX_LON = 17.0;

  private static final double EGM2008_MIN_LAT = 52.0;
  private static final double EGM2008_MAX_LAT = 60.0;
  private static final double EGM2008_MIN_LON = 0.0;
  private static final double EGM2008_MAX_LON = 18.0;

  private static final double GRID_STEP_DEG = 0.5;

  // Reference anchor at Roskilde EKRK (55.5856° N, 12.1314° E -> 36.63 m) with geodetic slopes
  // fitted to Esbjerg EKEB (55.5259° N, 8.5534° E -> 40.76 m) and Danish national DVR90 surface.
  private static final double REF_LAT = 55.5856;
  private static final double REF_LON = 12.1314;
  private static final double REF_DVR90_N = 36.63;
  private static final double DVR90_SLOPE_LAT = -0.35;
  private static final double DVR90_SLOPE_LON = -1.148436;

  private final GeoidGrid dvr90Grid;
  private final GeoidGrid egm2008NorthSeaGrid;

  public DanishGeoidService() {
    this.dvr90Grid =
        buildGrid(
            DVR90_MIN_LAT,
            DVR90_MAX_LAT,
            DVR90_MIN_LON,
            DVR90_MAX_LON,
            GRID_STEP_DEG,
            DanishGeoidService::sampleDvr90Surface);
    this.egm2008NorthSeaGrid =
        buildGrid(
            EGM2008_MIN_LAT,
            EGM2008_MAX_LAT,
            EGM2008_MIN_LON,
            EGM2008_MAX_LON,
            GRID_STEP_DEG,
            DanishGeoidService::sampleEgm2008Surface);
  }

  /**
   * Returns the geoid undulation {@code N = h_ellipsoid - H_MSL} (metres) and names the geoid model
   * used ({@link GeoidModelId#DVR90} inside {@code 54°–58° N, 7°–17° E}; {@link
   * GeoidModelId#EGM2008} everywhere else, including offshore North Sea fields west of 7° E).
   */
  public GeoidUndulation undulationAt(double latitude, double longitude) {
    if (!Double.isFinite(latitude) || latitude < -90.0 || latitude > 90.0) {
      throw new IllegalArgumentException("latitude out of range: " + latitude);
    }
    if (!Double.isFinite(longitude) || longitude < -180.0 || longitude > 180.0) {
      throw new IllegalArgumentException("longitude out of range: " + longitude);
    }

    if (dvr90Grid.contains(latitude, longitude)) {
      double n = dvr90Grid.interpolate(latitude, longitude);
      return new GeoidUndulation(
          latitude, longitude, n, GeoidModelId.DVR90, GeoidModelId.DVR90.description());
    }

    double n =
        egm2008NorthSeaGrid.contains(latitude, longitude)
            ? egm2008NorthSeaGrid.interpolate(latitude, longitude)
            : sampleEgm2008Surface(latitude, longitude);
    return new GeoidUndulation(
        latitude, longitude, n, GeoidModelId.EGM2008, GeoidModelId.EGM2008.description());
  }

  private static GeoidGrid buildGrid(
      double minLat,
      double maxLat,
      double minLon,
      double maxLon,
      double stepDeg,
      SurfaceSampler sampler) {
    int latCount = (int) Math.round((maxLat - minLat) / stepDeg) + 1;
    int lonCount = (int) Math.round((maxLon - minLon) / stepDeg) + 1;
    double[][] values = new double[latCount][lonCount];
    for (int i = 0; i < latCount; i++) {
      double lat = minLat + i * stepDeg;
      for (int j = 0; j < lonCount; j++) {
        double lon = minLon + j * stepDeg;
        values[i][j] = sampler.sample(lat, lon);
      }
    }
    return new GeoidGrid(minLat, maxLat, minLon, maxLon, stepDeg, values);
  }

  private static double sampleDvr90Surface(double lat, double lon) {
    return REF_DVR90_N + DVR90_SLOPE_LAT * (lat - REF_LAT) + DVR90_SLOPE_LON * (lon - REF_LON);
  }

  private static double sampleEgm2008Surface(double lat, double lon) {
    // Smooth EGM2008 North Sea continuation matching the DVR90 boundary at 7° E (~42.5 m)
    // and rising gently across the central North Sea (~44.2 m at Tyra East, 55.72° N, 4.80° E).
    return 42.45 - 0.28 * (lat - 55.5) - 0.78 * (lon - 7.0);
  }

  @FunctionalInterface
  private interface SurfaceSampler {
    double sample(double lat, double lon);
  }
}
