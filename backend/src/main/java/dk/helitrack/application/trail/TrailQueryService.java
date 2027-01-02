package dk.helitrack.application.trail;

import dk.helitrack.application.trail.TrailPositionReader.PositionObservation;
import dk.helitrack.domain.model.AltitudeReference;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.release.AircraftLabels;
import dk.helitrack.domain.release.ReleaseLabel;
import dk.helitrack.domain.trail.FlightTrailBuilder;
import dk.helitrack.domain.trail.TrailSegment;
import dk.helitrack.domain.trail.TrailSimplifier;
import dk.helitrack.domain.trail.TrailVertex;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Application service that loads time-windowed positions for an aircraft, splits across missing
 * data gaps ({@code HT-TRL-02}), and applies 3D height-aware simplification ({@code HT-TRL-03})
 * for the Trail API (Sub-Task 2.2.4).
 */
@Service
public class TrailQueryService {

  /** Maximum allowed single-request trail query span (24 hours). */
  public static final Duration MAX_QUERY_WINDOW = Duration.ofHours(24);

  private final TrailPositionReader positionReader;
  private final AircraftLabels labels;
  private final Duration defaultMaxGap;

  public TrailQueryService(
      TrailPositionReader positionReader,
      AircraftLabels labels,
      @Value("${helitrack.trails.max-gap:PT2M}") Duration defaultMaxGap) {
    this.positionReader = Objects.requireNonNull(positionReader, "positionReader must not be null");
    this.labels = Objects.requireNonNull(labels, "labels must not be null");
    this.defaultMaxGap = Objects.requireNonNull(defaultMaxGap, "defaultMaxGap must not be null");
  }

  /**
   * @param clearance of the person who asks. For an aircraft above it, the answer is the same as for
   *     one that was never seen
   */
  public TrailQueryResult queryTrail(
      ReleaseLabel clearance,
      Icao24 icao24,
      Instant fromInclusive,
      Instant toInclusive,
      double horizontalToleranceMetres,
      double verticalToleranceFeet) {
    Objects.requireNonNull(icao24, "icao24 must not be null");
    Objects.requireNonNull(fromInclusive, "fromInclusive must not be null");
    Objects.requireNonNull(toInclusive, "toInclusive must not be null");

    if (!toInclusive.isAfter(fromInclusive)) {
      throw new IllegalArgumentException("'to' must be strictly after 'from'");
    }
    if (Duration.between(fromInclusive, toInclusive).compareTo(MAX_QUERY_WINDOW) > 0) {
      throw new IllegalArgumentException(
          "Trail query window cannot exceed " + MAX_QUERY_WINDOW.toHours() + " hours");
    }
    if (!Double.isFinite(horizontalToleranceMetres) || horizontalToleranceMetres <= 0.0) {
      throw new IllegalArgumentException("horizontalToleranceMetres must be positive");
    }
    if (!Double.isFinite(verticalToleranceFeet) || verticalToleranceFeet <= 0.0) {
      throw new IllegalArgumentException("verticalToleranceFeet must be positive");
    }

    List<PositionObservation> observations =
        labels.of(icao24).isReleasedTo(clearance)
            ? positionReader.findPositions(icao24, fromInclusive, toInclusive)
            : List.of();
    if (observations.isEmpty()) {
      return new TrailQueryResult(
          icao24,
          fromInclusive,
          toInclusive,
          horizontalToleranceMetres,
          verticalToleranceFeet,
          0,
          0,
          List.of());
    }

    // Group observations by surveillance source while preserving order.
    Map<String, List<PositionObservation>> bySource = new LinkedHashMap<>();
    for (PositionObservation obs : observations) {
      bySource.computeIfAbsent(obs.sourceId(), k -> new ArrayList<>()).add(obs);
    }

    List<TrailSegment> simplifiedSegments = new ArrayList<>();
    for (Map.Entry<String, List<PositionObservation>> entry : bySource.entrySet()) {
      String sourceId = entry.getKey();
      List<PositionObservation> sourceObs = entry.getValue();
      AltitudeReference ref = sourceObs.getFirst().verticalReference();
      List<TrailVertex> vertices = sourceObs.stream().map(PositionObservation::vertex).toList();

      List<TrailSegment> legs =
          FlightTrailBuilder.buildSegments(icao24, sourceId, ref, vertices, defaultMaxGap);
      for (TrailSegment leg : legs) {
        simplifiedSegments.add(
            TrailSimplifier.simplify(leg, horizontalToleranceMetres, verticalToleranceFeet));
      }
    }

    simplifiedSegments.sort(Comparator.comparing(TrailSegment::startedAt));
    int simplifiedPoints = simplifiedSegments.stream().mapToInt(TrailSegment::pointCount).sum();

    return new TrailQueryResult(
        icao24,
        fromInclusive,
        toInclusive,
        horizontalToleranceMetres,
        verticalToleranceFeet,
        observations.size(),
        simplifiedPoints,
        List.copyOf(simplifiedSegments));
  }

  public record TrailQueryResult(
      Icao24 icao24,
      Instant from,
      Instant to,
      double horizontalToleranceMetres,
      double verticalToleranceFeet,
      int rawPointCount,
      int simplifiedPointCount,
      List<TrailSegment> segments) {}
}
