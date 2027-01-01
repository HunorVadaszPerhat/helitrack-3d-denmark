package dk.helitrack.application.traffic;

import dk.helitrack.domain.classification.AircraftClassification;
import dk.helitrack.domain.model.TrackState;
import java.util.Objects;

/**
 * Active track entry combining monotonic {@link TrackState} with the latest {@link
 * AircraftClassification} decision (Sub-Task 1.5.1).
 *
 * @param systemTrackNumber the same number for every source that sees the same aircraft (Sub-Task
 *     3.3.1, {@code HT-RAP-01})
 */
public record TrackedAircraft(
    TrackState trackState, AircraftClassification classification, int systemTrackNumber) {

  public TrackedAircraft {
    Objects.requireNonNull(trackState, "trackState must not be null");
  }
}
