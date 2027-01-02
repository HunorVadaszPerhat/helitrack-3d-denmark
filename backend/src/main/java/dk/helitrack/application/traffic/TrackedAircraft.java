package dk.helitrack.application.traffic;

import dk.helitrack.domain.classification.AircraftClassification;
import dk.helitrack.domain.model.TrackState;
import dk.helitrack.domain.release.ReleaseLabel;
import java.util.Objects;

/**
 * Active track entry combining monotonic {@link TrackState} with the latest {@link
 * AircraftClassification} decision (Sub-Task 1.5.1).
 *
 * @param systemTrackNumber the same number for every source that sees the same aircraft (Sub-Task
 *     3.3.1, {@code HT-RAP-01})
 * @param label who may see it (Sub-Task 3.6.3)
 */
public record TrackedAircraft(
    TrackState trackState,
    AircraftClassification classification,
    int systemTrackNumber,
    ReleaseLabel label) {

  public TrackedAircraft {
    Objects.requireNonNull(trackState, "trackState must not be null");
    Objects.requireNonNull(label, "label must not be null");
  }
}
