package dk.helitrack.application.trail;

import dk.helitrack.domain.model.AltitudeReference;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.trail.TrailVertex;
import java.time.Instant;
import java.util.List;

/**
 * Outbound port for loading time-ordered 3D position observations for an aircraft within a query
 * window (Sub-Task 2.2.4).
 */
public interface TrailPositionReader {

  List<PositionObservation> findPositions(
      Icao24 icao24, Instant fromInclusive, Instant toInclusive);

  record PositionObservation(
      String sourceId, AltitudeReference verticalReference, TrailVertex vertex) {}
}
