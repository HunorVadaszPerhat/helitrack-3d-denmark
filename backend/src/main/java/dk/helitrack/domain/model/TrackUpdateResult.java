package dk.helitrack.domain.model;

import java.util.Objects;

/**
 * Immutable pair returned by {@link TrackState#apply(PositionReport)} containing the resulting
 * {@link TrackState} and the {@link UpdateOutcome}.
 */
public record TrackUpdateResult(TrackState state, UpdateOutcome outcome) {

  public TrackUpdateResult {
    Objects.requireNonNull(state, "state must not be null");
    Objects.requireNonNull(outcome, "outcome must not be null");
  }

  public boolean wasAccepted() {
    return outcome == UpdateOutcome.ACCEPTED;
  }
}
