package dk.helitrack.application.traffic;

import dk.helitrack.domain.classification.AircraftClassification;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.TrackUpdateResult;
import java.util.List;

/**
 * Port for storing and querying active aircraft tracks keyed by {@code (icao24, source)}
 * (Sub-Task 1.5.1).
 */
public interface TrackStore {

  /** Applies a validated {@link PositionReport} monotonically and updates classification. */
  TrackUpdateResult upsert(PositionReport report, AircraftClassification classification);

  /** Returns a snapshot of all currently tracked aircraft across all sources. */
  List<TrackedAircraft> findAll();

  /** Returns the current number of active tracks in the store. */
  int size();

  /** Removes all tracks from the store (primarily for test isolation). */
  void clear();
}
