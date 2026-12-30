package dk.helitrack.domain.obstacle;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Pure-Java 2D spatial grid index over projected {@code EPSG:25832} (UTM Zone 32N) metres for
 * sub-millisecond nearest-obstacle lookup and 3D clearance calculation (Sub-Task 2.6.3; {@code
 * HT-OBS-01}).
 *
 * <p>Immutable and thread-safe once built. Pre-filters candidates in {@code O(1)} amortised grid
 * lookups before evaluating exact 3D Euclidean distance to each turbine's swept rotor cylinder.
 */
public final class TurbineSpatialIndex {

  private static final double CELL_SIZE_METRES = 2000.0;

  private final Map<Long, List<TurbineObstacleGeometry>> grid;
  private final int size;

  private TurbineSpatialIndex(Map<Long, List<TurbineObstacleGeometry>> grid, int size) {
    this.grid = grid;
    this.size = size;
  }

  /** Builds an immutable spatial index from a list of {@link TurbineObstacleGeometry} items. */
  public static TurbineSpatialIndex build(List<TurbineObstacleGeometry> obstacles) {
    Objects.requireNonNull(obstacles, "obstacles must not be null");
    Map<Long, List<TurbineObstacleGeometry>> mutable = new HashMap<>();
    for (TurbineObstacleGeometry geom : obstacles) {
      WindTurbine t = geom.turbine();
      long key = cellKey(cellCoord(t.utm32EastingMetres()), cellCoord(t.utm32NorthingMetres()));
      mutable.computeIfAbsent(key, ignored -> new ArrayList<>()).add(geom);
    }
    Map<Long, List<TurbineObstacleGeometry>> frozen = new HashMap<>(mutable.size());
    for (Map.Entry<Long, List<TurbineObstacleGeometry>> entry : mutable.entrySet()) {
      frozen.put(entry.getKey(), List.copyOf(entry.getValue()));
    }
    return new TurbineSpatialIndex(Map.copyOf(frozen), obstacles.size());
  }

  /** Returns the total number of indexed turbines. */
  public int size() {
    return size;
  }

  /**
   * Evaluates one aircraft position (WGS-84 lat/lon + QNH-corrected altitude MSL in metres) against
   * all nearby offshore turbines within {@code margins.searchRadiusMetres()}, sorted by 3D distance
   * ascending.
   */
  public List<ObstacleClearanceResult> evaluateTrack(
      double latitude, double longitude, double altitudeMslMetres, ClearanceMargins margins) {
    Objects.requireNonNull(margins, "margins must not be null");
    if (!Double.isFinite(latitude)
        || latitude < -90.0
        || latitude > 90.0
        || !Double.isFinite(longitude)
        || longitude < -180.0
        || longitude > 180.0
        || !Double.isFinite(altitudeMslMetres)) {
      throw new IllegalArgumentException("Aircraft coordinates and altitude must be finite");
    }

    if (size == 0) {
      return List.of();
    }

    Utm32Projection.Utm32Point aircraftUtm = Utm32Projection.wgs84ToUtm32(latitude, longitude);
    double ax = aircraftUtm.eastingMetres();
    double ay = aircraftUtm.northingMetres();
    double searchRadius = margins.searchRadiusMetres();

    int minCellX = cellCoord(ax - searchRadius);
    int maxCellX = cellCoord(ax + searchRadius);
    int minCellY = cellCoord(ay - searchRadius);
    int maxCellY = cellCoord(ay + searchRadius);

    List<ObstacleClearanceResult> results = new ArrayList<>();
    for (int cx = minCellX; cx <= maxCellX; cx++) {
      for (int cy = minCellY; cy <= maxCellY; cy++) {
        List<TurbineObstacleGeometry> bucket = grid.get(cellKey(cx, cy));
        if (bucket == null) {
          continue;
        }
        for (TurbineObstacleGeometry geom : bucket) {
          WindTurbine t = geom.turbine();
          double dx = ax - t.utm32EastingMetres();
          double dy = ay - t.utm32NorthingMetres();
          double centerDist = Math.hypot(dx, dy);
          if (centerDist > searchRadius + geom.rotorRadiusMetres()) {
            continue;
          }
          results.add(evaluateSingle(geom, centerDist, altitudeMslMetres, margins));
        }
      }
    }

    results.sort(Comparator.comparingDouble(ObstacleClearanceResult::distance3dMetres));
    return results;
  }

  private static ObstacleClearanceResult evaluateSingle(
      TurbineObstacleGeometry geom,
      double centerDistMetres,
      double altitudeMslMetres,
      ClearanceMargins margins) {
    double horizClearance = Math.max(0.0, centerDistMetres - geom.rotorRadiusMetres());

    boolean estimated;
    double effectiveTipHeightMsl;
    if (geom.foundationHeightMissing()) {
      estimated = true;
      // Never assume foundation = 0; apply conservative offshore allowance so safety alerts still fire.
      effectiveTipHeightMsl =
          geom.tipHeightAboveFoundationMetres()
              + margins.conservativeMissingFoundationAllowanceMetres();
    } else {
      estimated = false;
      effectiveTipHeightMsl = geom.tipHeightMslMetres();
    }

    double vertClearance = altitudeMslMetres - effectiveTipHeightMsl;
    double vertGap = Math.max(0.0, vertClearance);
    double distance3d = Math.hypot(horizClearance, vertGap);

    boolean breached =
        horizClearance < margins.horizontalMarginMetres()
            && vertClearance < margins.verticalMarginMetres();

    ClearanceSeverity severity;
    if (!breached) {
      severity = ClearanceSeverity.CLEAR;
    } else if (horizClearance < margins.horizontalMarginMetres() * 0.5
        && vertClearance < margins.verticalMarginMetres() * 0.5) {
      severity = ClearanceSeverity.WARNING;
    } else {
      severity = ClearanceSeverity.CAUTION;
    }

    return new ObstacleClearanceResult(
        geom,
        centerDistMetres,
        horizClearance,
        vertClearance,
        distance3d,
        severity,
        breached,
        estimated);
  }

  private static int cellCoord(double metres) {
    return (int) Math.floor(metres / CELL_SIZE_METRES);
  }

  private static long cellKey(int cx, int cy) {
    return (((long) cx) << 32) | (cy & 0xffffffffL);
  }
}
