package dk.helitrack.application.traffic;

import dk.helitrack.domain.classification.AircraftClassification;
import dk.helitrack.domain.model.TrackState;
import java.util.Objects;

/**
 * Active track entry combining monotonic {@link TrackState} with the latest {@link
 * AircraftClassification} decision (Sub-Task 1.5.1).
 */
public record TrackedAircraft(TrackState trackState, AircraftClassification classification) {

  public TrackedAircraft {
    Objects.requireNonNull(trackState, "trackState must not be null");
  }
}
