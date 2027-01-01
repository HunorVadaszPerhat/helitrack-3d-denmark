package dk.helitrack.application.traffic;

import dk.helitrack.domain.airpicture.SystemTrack;
import dk.helitrack.domain.classification.AircraftClassification;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.model.TrackUpdateResult;
import java.time.Instant;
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

  /** Returns one fused track per aircraft, whatever number of sources sees it (Sub-Task 3.3.2). */
  List<SystemTrack> systemTracks();

  /**
   * Removes the tracks of {@code source} whose latest position applied before {@code cutoff}, and
   * returns how many were removed. Tracks of other sources are not touched (Sub-Task 3.2.6).
   */
  int removeOlderThan(SurveillanceSource source, Instant cutoff);

  /** Returns the current number of active tracks in the store. */
  int size();

  /** Removes all tracks from the store (primarily for test isolation). */
  void clear();
}
