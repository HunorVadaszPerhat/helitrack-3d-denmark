package dk.helitrack.domain.prediction;

import java.util.Objects;

/** Track input pairing an aircraft identifier with its current {@link KinematicState} (2.7.4). */
public record ConflictTrack(String icao24, KinematicState state) {

  public ConflictTrack {
    if (icao24 == null || icao24.isBlank()) {
      throw new IllegalArgumentException("icao24 must not be blank");
    }
    icao24 = icao24.trim().toUpperCase();
    Objects.requireNonNull(state, "state must not be null");
  }
}
