package dk.helitrack.application.traffic;

import dk.helitrack.domain.airpicture.SystemTrack;
import dk.helitrack.domain.classification.AircraftClassification;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.model.TrackUpdateResult;
import dk.helitrack.domain.release.ReleaseLabel;
import java.time.Instant;
import java.util.List;

/**
 * Port for storing and querying active aircraft tracks keyed by {@code (icao24, source)}
 * (Sub-Task 1.5.1).
 *
 * <p>Nobody can read it without saying for whom (Sub-Task 3.6.3). A result for a person is made from
 * the tracks that this person may see, and from no others. To leave them out of the result is too
 * late: a number, or the alarm of another aircraft, could still depend on them.
 */
public interface TrackStore {

  /** Applies a validated {@link PositionReport} monotonically and updates classification. */
  TrackUpdateResult upsert(PositionReport report, AircraftClassification classification);

  /** Returns the tracked aircraft across all sources that are released to {@code clearance}. */
  List<TrackedAircraft> findAll(ReleaseLabel clearance);

  /**
   * Returns one fused track per aircraft, whatever number of sources sees it (Sub-Task 3.3.2).
   * Without an address nobody knows the label, so such a track is for the highest clearance only.
   */
  List<SystemTrack> systemTracks(ReleaseLabel clearance);

  /**
   * Removes the tracks of {@code source} whose latest position applied before {@code cutoff}, and
   * returns how many were removed. Tracks of other sources are not touched (Sub-Task 3.2.6).
   */
  int removeOlderThan(SurveillanceSource source, Instant cutoff);

  /** Number of all active tracks, for the system itself. Not for an answer to a person. */
  int size();

  /** Removes all tracks from the store (primarily for test isolation). */
  void clear();
}
