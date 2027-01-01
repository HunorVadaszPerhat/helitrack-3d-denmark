package dk.helitrack.domain.airpicture;

import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.Icao24;
import java.util.Objects;
import java.util.UUID;

/**
 * One recorded change of identity (Sub-Task 3.3.3).
 *
 * @param trackId identifies the track for ever; {@code trackNumber} starts at 1 again after a
 *     restart, so it cannot
 * @param previous the identity before
 * @param current the identity after, with reason, author and time
 */
public record IdentityChange(
    UUID trackId,
    int trackNumber,
    DataProvenance provenance,
    Icao24 icao24,
    Identity previous,
    TrackIdentity current) {

  public IdentityChange {
    Objects.requireNonNull(trackId, "trackId must not be null");
    Objects.requireNonNull(provenance, "provenance must not be null");
    Objects.requireNonNull(icao24, "icao24 must not be null");
    Objects.requireNonNull(previous, "previous must not be null");
    Objects.requireNonNull(current.since(), "a recorded change needs a time");
  }
}
