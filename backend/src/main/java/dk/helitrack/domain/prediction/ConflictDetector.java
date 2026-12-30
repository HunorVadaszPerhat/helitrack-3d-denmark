package dk.helitrack.domain.prediction;

import dk.helitrack.domain.obstacle.Utm32Projection;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Short-Term Conflict Alert (STCA) detector computing exact 3D Closest Point of Approach (CPA) and
 * simultaneous horizontal + vertical loss-of-separation intervals in projected {@code EPSG:25832}
 * metres (Sub-Task 2.7.4; {@code HT-PRD-02}).
 *
 * <p>Uses 2D spatial grid pre-filtering so evaluating 1,000 tracks completes well within the 200 ms
 * budget.
 */
public final class ConflictDetector {

  private ConflictDetector() {}

  private record ProjectedTrack(
      String icao24,
      double x,
      double y,
      double z,
      double vx,
      double vy,
      double vz,
      double trackDegrees,
      double speedMps) {}

  /** Evaluates one aircraft pair for predicted loss of separation within {@code params.lookAheadSeconds()}. */
  public static ConflictDetectionResult evaluatePair(
      ConflictTrack a, ConflictTrack b, ConflictParameters params) {
    Objects.requireNonNull(a, "a must not be null");
    Objects.requireNonNull(b, "b must not be null");
    Objects.requireNonNull(params, "params must not be null");
    return evaluateProjectedPair(project(a), project(b), params);
  }

  /**
   * Detects all predicted conflicts among {@code tracks} using 2D spatial pre-filtering in {@code
   * EPSG:25832} metres, returning predicted conflicts sorted by {@code
   * timeToLossOfSeparationSeconds} ascending.
   */
  public static List<ConflictDetectionResult> detectConflicts(
      List<ConflictTrack> tracks, ConflictParameters params) {
    Objects.requireNonNull(tracks, "tracks must not be null");
    Objects.requireNonNull(params, "params must not be null");
    int n = tracks.size();
    if (n < 2) {
      return List.of();
    }

    ProjectedTrack[] projected = new ProjectedTrack[n];
    double maxSpeed = 0.0;
    for (int i = 0; i < n; i++) {
      ProjectedTrack pt = project(tracks.get(i));
      projected[i] = pt;
      if (pt.speedMps > maxSpeed) {
        maxSpeed = pt.speedMps;
      }
    }

    // Two tracks farther apart than H + 2 * maxSpeed * T can never breach horizontal separation H
    // within look-ahead time T.
    double cellSize =
        Math.max(
            params.horizontalSeparationMetres() + 2.0 * maxSpeed * params.lookAheadSeconds(),
            5_000.0);

    Map<Long, List<Integer>> grid = new HashMap<>(n);
    int[] cellXs = new int[n];
    int[] cellYs = new int[n];
    for (int i = 0; i < n; i++) {
      int cx = (int) Math.floor(projected[i].x / cellSize);
      int cy = (int) Math.floor(projected[i].y / cellSize);
      cellXs[i] = cx;
      cellYs[i] = cy;
      grid.computeIfAbsent(cellKey(cx, cy), ignored -> new ArrayList<>(4)).add(i);
    }

    double maxHorizStartDistSq = cellSize * cellSize;
    List<ConflictDetectionResult> conflicts = new ArrayList<>();

    for (int i = 0; i < n; i++) {
      ProjectedTrack a = projected[i];
      int cx = cellXs[i];
      int cy = cellYs[i];

      for (int dx = -1; dx <= 1; dx++) {
        for (int dy = -1; dy <= 1; dy++) {
          List<Integer> bucket = grid.get(cellKey(cx + dx, cy + dy));
          if (bucket == null) {
            continue;
          }
          for (int k = 0; k < bucket.size(); k++) {
            int j = bucket.get(k);
            if (j <= i) {
              continue;
            }
            ProjectedTrack b = projected[j];
            double rx = b.x - a.x;
            double ry = b.y - a.y;
            if (rx * rx + ry * ry > maxHorizStartDistSq) {
              continue;
            }
            ConflictDetectionResult res = evaluateProjectedPair(a, b, params);
            if (res.conflictPredicted()) {
              conflicts.add(res);
            }
          }
        }
      }
    }

    conflicts.sort(
        Comparator.comparingDouble(ConflictDetectionResult::timeToLossOfSeparationSeconds));
    return conflicts;
  }

  private static ConflictDetectionResult evaluateProjectedPair(
      ProjectedTrack a, ProjectedTrack b, ConflictParameters params) {
    double dx = b.x - a.x;
    double dy = b.y - a.y;
    double dz = b.z - a.z;

    double dvx = b.vx - a.vx;
    double dvy = b.vy - a.vy;
    double dvz = b.vz - a.vz;

    double currentHoriz = Math.hypot(dx, dy);
    double currentVert = Math.abs(dz);
    double lookAhead = params.lookAheadSeconds();
    double hThresh = params.horizontalSeparationMetres();
    double vThresh = params.verticalSeparationMetres();

    double dvSq = dvx * dvx + dvy * dvy;
    double dot = dx * dvx + dy * dvy; // < 0 means closing horizontally, >= 0 means diverging/parallel

    double tCpa;
    if (dvSq < 1e-9) {
      tCpa = 0.0;
    } else {
      tCpa = Math.clamp(-dot / dvSq, 0.0, lookAhead);
    }

    double cpaDx = dx + dvx * tCpa;
    double cpaDy = dy + dvy * tCpa;
    double cpaDz = dz + dvz * tCpa;
    double horizCpa = Math.hypot(cpaDx, cpaDy);
    double vertAtCpa = Math.abs(cpaDz);

    EncounterGeometry geometry = classifyGeometry(a, b, dot);

    // Exact horizontal breach interval [tH0, tH1] inside [0, lookAhead] where ||d + t*dv||^2 < H^2.
    double[] horizInterval = solveQuadraticInterval(dx, dy, dvx, dvy, hThresh, lookAhead);
    // Exact vertical breach interval [tV0, tV1] inside [0, lookAhead] where |dz + t*dvz| < V.
    double[] vertInterval = solveLinearInterval(dz, dvz, vThresh, lookAhead);

    boolean conflict = false;
    double tLoss = Double.POSITIVE_INFINITY;
    if (horizInterval != null && vertInterval != null) {
      double overlapStart = Math.max(horizInterval[0], vertInterval[0]);
      double overlapEnd = Math.min(horizInterval[1], vertInterval[1]);
      if (overlapStart <= overlapEnd) {
        conflict = true;
        tLoss = overlapStart;
      }
    }

    String reason =
        conflict
            ? String.format(
                Locale.ROOT,
                "%s conflict predicted in %.1f s (CPA %.0f m horiz, %.0f m vert at t=%.1f s)",
                geometry,
                tLoss,
                horizCpa,
                vertAtCpa,
                tCpa)
            : String.format(
                Locale.ROOT,
                "%s clear (min CPA %.0f m horiz, %.0f m vert within %.0f s)",
                geometry,
                horizCpa,
                vertAtCpa,
                lookAhead);

    return new ConflictDetectionResult(
        a.icao24,
        b.icao24,
        geometry,
        tCpa,
        conflict ? tLoss : -1.0,
        horizCpa,
        vertAtCpa,
        currentHoriz,
        currentVert,
        conflict,
        reason);
  }

  private static EncounterGeometry classifyGeometry(
      ProjectedTrack a, ProjectedTrack b, double rangeRateDot) {
    if (rangeRateDot >= 0.0) {
      return EncounterGeometry.DIVERGING;
    }
    double diff = Math.abs(a.trackDegrees - b.trackDegrees) % 360.0;
    if (diff > 180.0) {
      diff = 360.0 - diff;
    }
    if (diff >= 150.0) {
      return EncounterGeometry.HEAD_ON;
    }
    if (diff <= 30.0) {
      return EncounterGeometry.OVERTAKING;
    }
    return EncounterGeometry.CROSSING;
  }

  /** Solves (dx + t*dvx)^2 + (dy + t*dvy)^2 < hThresh^2 on t in [0, lookAhead]. */
  private static double[] solveQuadraticInterval(
      double dx, double dy, double dvx, double dvy, double hThresh, double lookAhead) {
    double a = dvx * dvx + dvy * dvy;
    double b = 2.0 * (dx * dvx + dy * dvy);
    double c = dx * dx + dy * dy - hThresh * hThresh;

    if (a < 1e-9) {
      return c < 0.0 ? new double[] {0.0, lookAhead} : null;
    }
    double disc = b * b - 4.0 * a * c;
    if (disc < 0.0) {
      return null;
    }
    double sqrtDisc = Math.sqrt(disc);
    double t0 = Math.max(0.0, (-b - sqrtDisc) / (2.0 * a));
    double t1 = Math.min(lookAhead, (-b + sqrtDisc) / (2.0 * a));
    return t0 <= t1 ? new double[] {t0, t1} : null;
  }

  /** Solves |dz + t*dvz| < vThresh on t in [0, lookAhead]. */
  private static double[] solveLinearInterval(
      double dz, double dvz, double vThresh, double lookAhead) {
    if (Math.abs(dvz) < 1e-9) {
      return Math.abs(dz) < vThresh ? new double[] {0.0, lookAhead} : null;
    }
    double t1 = (-vThresh - dz) / dvz;
    double t2 = (vThresh - dz) / dvz;
    double lo = Math.max(0.0, Math.min(t1, t2));
    double hi = Math.min(lookAhead, Math.max(t1, t2));
    return lo <= hi ? new double[] {lo, hi} : null;
  }

  private static ProjectedTrack project(ConflictTrack track) {
    KinematicState s = track.state();
    Utm32Projection.Utm32Point utm =
        Utm32Projection.wgs84ToUtm32(s.latitudeDegrees(), s.longitudeDegrees());
    double rad = Math.toRadians(s.trackDegrees());
    double vx = s.groundSpeedMps() * Math.sin(rad);
    double vy = s.groundSpeedMps() * Math.cos(rad);
    return new ProjectedTrack(
        track.icao24(),
        utm.eastingMetres(),
        utm.northingMetres(),
        s.altitudeMslMetres(),
        vx,
        vy,
        s.verticalRateMps(),
        s.trackDegrees(),
        s.groundSpeedMps());
  }

  private static long cellKey(int cx, int cy) {
    return (((long) cx) << 32) | (cy & 0xffffffffL);
  }
}
