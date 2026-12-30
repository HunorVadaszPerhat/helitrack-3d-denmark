package dk.helitrack.domain.trail;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 3D height-aware Douglas-Peucker trail simplifier (Sub-Task 2.2.3, {@code HT-TRL-03}).
 *
 * <p>Standard PostGIS {@code ST_Simplify} measures perpendicular deviation in 2D {@code (X, Y)}
 * only, which collapses vertical helicopter manoeuvres (such as a hover-climb over an offshore
 * wind turbine or helideck). This simplifier evaluates both horizontal deviation (in metres on a
 * local tangent plane) and vertical deviation (in feet / metres) using time-synchronized linear
 * interpolation along each candidate chord, guaranteeing every omitted vertex stays within both
 * {@code maxHorizontalErrorMetres} and {@code maxVerticalErrorFeet}.
 */
public final class TrailSimplifier {

  /** Standard earth mean radius in metres for local tangent-plane horizontal error calculation. */
  private static final double EARTH_RADIUS_METRES = 6_371_008.8;

  /** Exact international foot definition in metres. */
  public static final double METRES_PER_FOOT = 0.3048;

  /** Default horizontal error bound from HT-TRL-03 (50 metres). */
  public static final double DEFAULT_MAX_HORIZONTAL_ERROR_METRES = 50.0;

  /** Default vertical error bound from HT-TRL-03 (50 feet = 15.24 metres). */
  public static final double DEFAULT_MAX_VERTICAL_ERROR_FEET = 50.0;

  private TrailSimplifier() {}

  /** Simplifies a trail segment using the default HT-TRL-03 tolerances (50 m H, 50 ft V). */
  public static TrailSegment simplify(TrailSegment segment) {
    return simplify(segment, DEFAULT_MAX_HORIZONTAL_ERROR_METRES, DEFAULT_MAX_VERTICAL_ERROR_FEET);
  }

  /**
   * Simplifies {@code segment} while guaranteeing every omitted vertex deviates by at most {@code
   * maxHorizontalErrorMetres} horizontally and {@code maxVerticalErrorFeet} vertically.
   */
  public static TrailSegment simplify(
      TrailSegment segment, double maxHorizontalErrorMetres, double maxVerticalErrorFeet) {
    Objects.requireNonNull(segment, "segment must not be null");
    if (!Double.isFinite(maxHorizontalErrorMetres) || maxHorizontalErrorMetres <= 0.0) {
      throw new IllegalArgumentException(
          "maxHorizontalErrorMetres must be finite and positive: " + maxHorizontalErrorMetres);
    }
    if (!Double.isFinite(maxVerticalErrorFeet) || maxVerticalErrorFeet <= 0.0) {
      throw new IllegalArgumentException(
          "maxVerticalErrorFeet must be finite and positive: " + maxVerticalErrorFeet);
    }

    List<TrailVertex> vertices = segment.vertices();
    if (vertices.size() <= 2) {
      return segment;
    }

    double maxVerticalErrorMetres = maxVerticalErrorFeet * METRES_PER_FOOT;
    boolean[] keep = new boolean[vertices.size()];
    keep[0] = true;
    keep[vertices.size() - 1] = true;

    simplifyRange(
        vertices, 0, vertices.size() - 1, maxHorizontalErrorMetres, maxVerticalErrorMetres, keep);

    List<TrailVertex> simplified = new ArrayList<>();
    for (int i = 0; i < vertices.size(); i++) {
      if (keep[i]) {
        simplified.add(vertices.get(i));
      }
    }

    return new TrailSegment(
        segment.icao24(),
        segment.sourceId(),
        segment.verticalReference(),
        segment.startedAt(),
        segment.endedAt(),
        simplified);
  }

  /**
   * Computes exact worst-case horizontal (metres) and vertical (feet) deviations of {@code
   * simplified} relative to every vertex in {@code original} ({@code HT-TRL-03} verification).
   */
  public static ErrorAnalysis analyze(TrailSegment original, TrailSegment simplified) {
    Objects.requireNonNull(original, "original must not be null");
    Objects.requireNonNull(simplified, "simplified must not be null");

    List<TrailVertex> orig = original.vertices();
    List<TrailVertex> simp = simplified.vertices();

    double maxHorizM = 0.0;
    double maxVertM = 0.0;

    int simpIdx = 0;
    for (TrailVertex p : orig) {
      while (simpIdx < simp.size() - 2
          && simp.get(simpIdx + 1).timestamp().isBefore(p.timestamp())) {
        simpIdx++;
      }
      TrailVertex a = simp.get(simpIdx);
      TrailVertex b = simp.get(Math.min(simpIdx + 1, simp.size() - 1));
      Deviation dev = deviationFromChord(p, a, b);
      maxHorizM = Math.max(maxHorizM, dev.horizontalMetres());
      maxVertM = Math.max(maxVertM, dev.verticalMetres());
    }

    double origMinM = orig.stream().mapToDouble(TrailVertex::altitudeMetres).min().orElse(0.0);
    double origMaxM = orig.stream().mapToDouble(TrailVertex::altitudeMetres).max().orElse(0.0);
    double simpMinM = simp.stream().mapToDouble(TrailVertex::altitudeMetres).min().orElse(0.0);
    double simpMaxM = simp.stream().mapToDouble(TrailVertex::altitudeMetres).max().orElse(0.0);

    double highestErrFt = Math.abs(origMaxM - simpMaxM) / METRES_PER_FOOT;
    double lowestErrFt = Math.abs(origMinM - simpMinM) / METRES_PER_FOOT;
    double compressionRatio = 1.0 - ((double) simp.size() / (double) orig.size());

    return new ErrorAnalysis(
        orig.size(),
        simp.size(),
        compressionRatio,
        maxHorizM,
        maxVertM / METRES_PER_FOOT,
        highestErrFt,
        lowestErrFt);
  }

  private static void simplifyRange(
      List<TrailVertex> vertices,
      int startIdx,
      int endIdx,
      double maxHorizM,
      double maxVertM,
      boolean[] keep) {
    if (endIdx - startIdx <= 1) {
      return;
    }

    TrailVertex start = vertices.get(startIdx);
    TrailVertex end = vertices.get(endIdx);

    int worstIdx = -1;
    double worstScore = 0.0;

    for (int i = startIdx + 1; i < endIdx; i++) {
      Deviation dev = deviationFromChord(vertices.get(i), start, end);
      double score = Math.max(dev.horizontalMetres() / maxHorizM, dev.verticalMetres() / maxVertM);
      if (score > worstScore) {
        worstScore = score;
        worstIdx = i;
      }
    }

    if (worstIdx != -1 && worstScore > 1.0) {
      keep[worstIdx] = true;
      simplifyRange(vertices, startIdx, worstIdx, maxHorizM, maxVertM, keep);
      simplifyRange(vertices, worstIdx, endIdx, maxHorizM, maxVertM, keep);
    }
  }

  private static Deviation deviationFromChord(TrailVertex p, TrailVertex a, TrailVertex b) {
    double t = interpolationFactor(p, a, b);

    double midLatRad = Math.toRadians((a.latitudeDeg() + b.latitudeDeg()) * 0.5);
    double cosLat = Math.cos(midLatRad);

    double bEast = Math.toRadians(b.longitudeDeg() - a.longitudeDeg()) * cosLat * EARTH_RADIUS_METRES;
    double bNorth = Math.toRadians(b.latitudeDeg() - a.latitudeDeg()) * EARTH_RADIUS_METRES;

    double pEast = Math.toRadians(p.longitudeDeg() - a.longitudeDeg()) * cosLat * EARTH_RADIUS_METRES;
    double pNorth = Math.toRadians(p.latitudeDeg() - a.latitudeDeg()) * EARTH_RADIUS_METRES;

    double expectedEast = t * bEast;
    double expectedNorth = t * bNorth;
    double expectedAltM = a.altitudeMetres() + t * (b.altitudeMetres() - a.altitudeMetres());

    double horizM = Math.hypot(pEast - expectedEast, pNorth - expectedNorth);
    double vertM = Math.abs(p.altitudeMetres() - expectedAltM);
    return new Deviation(horizM, vertM);
  }

  private static double interpolationFactor(TrailVertex p, TrailVertex a, TrailVertex b) {
    long totalNanos = Duration.between(a.timestamp(), b.timestamp()).toNanos();
    if (totalNanos <= 0L) {
      return 0.0;
    }
    long elapsedNanos = Duration.between(a.timestamp(), p.timestamp()).toNanos();
    double t = (double) elapsedNanos / (double) totalNanos;
    return Math.max(0.0, Math.min(1.0, t));
  }

  private record Deviation(double horizontalMetres, double verticalMetres) {}

  /** Quantitative accuracy report for one simplification run ({@code HT-TRL-03}). */
  public record ErrorAnalysis(
      int originalVertexCount,
      int simplifiedVertexCount,
      double compressionRatio,
      double maxHorizontalErrorMetres,
      double maxVerticalErrorFeet,
      double highestPointErrorFeet,
      double lowestPointErrorFeet) {}
}
