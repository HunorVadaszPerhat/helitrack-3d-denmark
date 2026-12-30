package dk.helitrack.domain.trail;

import dk.helitrack.domain.model.AltitudeReference;
import dk.helitrack.domain.model.Icao24;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Builds time-ordered 3D flight-leg segments from raw position observations and strictly splits
 * whenever consecutive observations are separated by a gap longer than {@code maxGap} (Sub-Task
 * 2.2.2, {@code HT-TRL-02}).
 *
 * <p>Never bridges a surveillance dropout with a fabricated straight line across the gap. Isolated
 * single-point observations (fewer than 2 vertices) are omitted because a single point cannot form
 * a valid {@code LineStringZ}.
 */
public final class FlightTrailBuilder {

  /** Default maximum tolerated gap between consecutive points before starting a new leg (2 min). */
  public static final Duration DEFAULT_MAX_GAP = Duration.ofMinutes(2);

  private FlightTrailBuilder() {}

  /**
   * Sorts {@code observations} by timestamp ascending, deduplicates identical timestamps, and
   * splits into continuous {@link TrailSegment}s wherever {@code gap > maxGap}.
   */
  public static List<TrailSegment> buildSegments(
      Icao24 icao24,
      String sourceId,
      AltitudeReference verticalReference,
      List<TrailVertex> observations,
      Duration maxGap) {
    Objects.requireNonNull(icao24, "icao24 must not be null");
    Objects.requireNonNull(sourceId, "sourceId must not be null");
    Objects.requireNonNull(verticalReference, "verticalReference must not be null");
    Objects.requireNonNull(observations, "observations must not be null");
    Objects.requireNonNull(maxGap, "maxGap must not be null");
    if (maxGap.isNegative() || maxGap.isZero()) {
      throw new IllegalArgumentException("maxGap must be a positive duration: " + maxGap);
    }

    if (observations.size() < 2) {
      return List.of();
    }

    // 1. Sort strictly by timestamp ascending and collapse duplicate timestamps (keeping first).
    List<TrailVertex> sorted =
        observations.stream().sorted(Comparator.comparing(TrailVertex::timestamp)).toList();

    List<TrailSegment> segments = new ArrayList<>();
    List<TrailVertex> current = new ArrayList<>();
    Instant lastTimestamp = null;

    for (TrailVertex vertex : sorted) {
      if (lastTimestamp != null) {
        if (vertex.timestamp().equals(lastTimestamp)) {
          continue;
        }
        Duration gap = Duration.between(lastTimestamp, vertex.timestamp());
        if (gap.compareTo(maxGap) > 0) {
          flushIfValid(segments, icao24, sourceId, verticalReference, current);
          current = new ArrayList<>();
        }
      }
      current.add(vertex);
      lastTimestamp = vertex.timestamp();
    }

    flushIfValid(segments, icao24, sourceId, verticalReference, current);
    return List.copyOf(segments);
  }

  private static void flushIfValid(
      List<TrailSegment> out,
      Icao24 icao24,
      String sourceId,
      AltitudeReference verticalReference,
      List<TrailVertex> vertices) {
    if (vertices.size() >= 2) {
      out.add(
          new TrailSegment(
              icao24,
              sourceId,
              verticalReference,
              vertices.getFirst().timestamp(),
              vertices.getLast().timestamp(),
              vertices));
    }
  }
}
