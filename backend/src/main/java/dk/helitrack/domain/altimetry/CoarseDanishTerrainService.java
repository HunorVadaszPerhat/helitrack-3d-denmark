package dk.helitrack.domain.altimetry;

import dk.helitrack.domain.model.AltitudeReference;
import java.util.List;

/**
 * Coarse Danish terrain elevation grid for computing Height Above Ground (AGL) under every track
 * (Sub-Task 2.4.4).
 *
 * <p>Covers Denmark and the Danish North Sea ({@code 54.0°–58.0° N, 3.0°–16.0° E}) on a regular
 * {@code 0.05°} (~5.5 km) raster anchored to official Danish aerodrome and landmass elevations
 * (Roskilde EKRK = 44.5 m / 146 ft, Esbjerg EKEB = 29.6 m / 97 ft, Billund EKBI = 75.3 m / 247 ft,
 * Karup EKKA = 51.8 m / 170 ft, Kastrup EKCH = 5.2 m / 17 ft, Aalborg EKYT = 3.0 m / 10 ft,
 * Skrydstrup EKSP = 43.0 m / 141 ft, Bornholm EKRN = 15.8 m / 52 ft). All open water (North Sea,
 * Kattegat, Skagerrak, Øresund, Baltic) is treated strictly as {@code 0.0 m} ({@code 0 ft} MSL).
 *
 * <p>Phase 3 (Feature 3.4) replaces this coarse grid with the 10 m Danish Height Model (DHM)
 * behind the same terrain contract.
 */
public final class CoarseDanishTerrainService {

  public static final String SOURCE_NAME = "Coarse Danish Terrain Grid (0.05° DVR90 MSL)";
  public static final double FEET_PER_METRE = 1.0 / 0.3048;
  public static final double ON_GROUND_THRESHOLD_FEET = 15.0;

  private static final double MIN_LAT = 54.0;
  private static final double MAX_LAT = 58.0;
  private static final double MIN_LON = 3.0;
  private static final double MAX_LON = 16.0;
  private static final double STEP_DEG = 0.05;

  /** Approximate bounding boxes for Denmark's four main landmasses. */
  private static final List<LandBox> LAND_BOXES =
      List.of(
          // Jutland mainland (west coast starts east of 8.08° E; excludes Horns Rev & North Sea)
          new LandBox(54.80, 57.75, 8.15, 10.65),
          // Funen
          new LandBox(55.05, 55.60, 9.85, 10.85),
          // Zealand (Roskilde & Kastrup)
          new LandBox(55.00, 56.15, 11.10, 12.66),
          // Lolland / Falster
          new LandBox(54.55, 55.00, 11.00, 12.15),
          // Bornholm
          new LandBox(54.98, 55.30, 14.68, 15.16));

  /** Official Danish AIP aerodrome & topographic reference elevations (metres MSL). */
  private static final List<ElevationAnchor> ANCHORS =
      List.of(
          new ElevationAnchor(55.5856, 12.1314, 44.5), // EKRK Roskilde (146 ft)
          new ElevationAnchor(55.6159, 12.6454, 5.2), // EKCH Kastrup (17 ft)
          new ElevationAnchor(55.5259, 8.5534, 29.6), // EKEB Esbjerg (97 ft)
          new ElevationAnchor(56.2975, 9.1246, 51.8), // EKKA Karup (170 ft)
          new ElevationAnchor(57.0928, 9.8492, 3.0), // EKYT Aalborg (10 ft)
          new ElevationAnchor(55.7403, 9.1518, 75.3), // EKBI Billund (247 ft)
          new ElevationAnchor(55.2256, 9.2639, 43.0), // EKSP Skrydstrup (141 ft)
          new ElevationAnchor(55.0633, 14.7596, 15.8), // EKRN Bornholm (52 ft)
          new ElevationAnchor(55.4767, 10.3309, 17.1) // EKOD Odense (56 ft)
          );

  private final GeoidGrid elevationGridMetres;

  public CoarseDanishTerrainService() {
    int latCount = (int) Math.round((MAX_LAT - MIN_LAT) / STEP_DEG) + 1;
    int lonCount = (int) Math.round((MAX_LON - MIN_LON) / STEP_DEG) + 1;
    double[][] grid = new double[latCount][lonCount];
    for (int i = 0; i < latCount; i++) {
      double lat = MIN_LAT + i * STEP_DEG;
      for (int j = 0; j < lonCount; j++) {
        double lon = MIN_LON + j * STEP_DEG;
        grid[i][j] = isLand(lat, lon) ? interpolateLandElevationMetres(lat, lon) : 0.0;
      }
    }
    this.elevationGridMetres = new GeoidGrid(MIN_LAT, MAX_LAT, MIN_LON, MAX_LON, STEP_DEG, grid);
  }

  /** Samples the coarse terrain elevation (metres and feet MSL) at {@code (latitude, longitude)}. */
  public TerrainElevation elevationAt(double latitude, double longitude) {
    if (!Double.isFinite(latitude) || latitude < -90.0 || latitude > 90.0) {
      throw new IllegalArgumentException("latitude out of range: " + latitude);
    }
    if (!Double.isFinite(longitude) || longitude < -180.0 || longitude > 180.0) {
      throw new IllegalArgumentException("longitude out of range: " + longitude);
    }

    if (!isLand(latitude, longitude) || !elevationGridMetres.contains(latitude, longitude)) {
      return new TerrainElevation(latitude, longitude, 0.0, 0.0, SurfaceType.WATER, SOURCE_NAME);
    }

    double elevM = Math.max(0.0, elevationGridMetres.interpolate(latitude, longitude));
    return new TerrainElevation(
        latitude, longitude, elevM, elevM * FEET_PER_METRE, SurfaceType.LAND, SOURCE_NAME);
  }

  /**
   * Computes Height Above Ground (AGL) in feet from a QNH-corrected altitude above Mean Sea Level
   * and WGS-84 horizontal coordinates.
   */
  public HeightAboveGround heightAboveGround(
      double altitudeMslFeet, double latitude, double longitude) {
    if (!Double.isFinite(altitudeMslFeet)) {
      throw new IllegalArgumentException("altitudeMslFeet must be finite");
    }
    TerrainElevation terrain = elevationAt(latitude, longitude);
    double aglFeet = altitudeMslFeet - terrain.elevationFeetMsl();
    boolean onGround =
        terrain.surfaceType() == SurfaceType.LAND
            && Math.abs(aglFeet) <= ON_GROUND_THRESHOLD_FEET;
    return new HeightAboveGround(
        altitudeMslFeet,
        terrain.elevationFeetMsl(),
        aglFeet,
        AltitudeReference.GROUND_LEVEL,
        terrain.surfaceType(),
        terrain.source(),
        onGround);
  }

  private static boolean isLand(double lat, double lon) {
    for (LandBox box : LAND_BOXES) {
      if (box.contains(lat, lon)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Inverse-distance-weighted interpolation over Danish elevation anchors (power = 4 for tight
   * local fidelity around each aerodrome without harsh discontinuities).
   */
  private static double interpolateLandElevationMetres(double lat, double lon) {
    double weightedSum = 0.0;
    double weightTotal = 0.0;
    for (ElevationAnchor anchor : ANCHORS) {
      double dLat = lat - anchor.lat();
      double dLon = (lon - anchor.lon()) * 0.56; // cos(55.6°) longitude scaling
      double distSq = dLat * dLat + dLon * dLon;
      if (distSq < 1e-10) {
        return anchor.elevationMetres();
      }
      double weight = 1.0 / (distSq * distSq);
      weightedSum += weight * anchor.elevationMetres();
      weightTotal += weight;
    }
    return weightedSum / weightTotal;
  }

  private record LandBox(double minLat, double maxLat, double minLon, double maxLon) {
    boolean contains(double lat, double lon) {
      return lat >= minLat && lat <= maxLat && lon >= minLon && lon <= maxLon;
    }
  }

  private record ElevationAnchor(double lat, double lon, double elevationMetres) {}
}
