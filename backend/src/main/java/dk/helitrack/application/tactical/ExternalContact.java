package dk.helitrack.application.tactical;

import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.Wgs84Position;
import java.time.Instant;

/**
 * Something that an external system reported (Sub-Task 3.3.5). Nobody has verified it: it is shown,
 * but it never becomes a track, changes one, or is passed on.
 *
 * @param uid name given by the sender, unique there
 * @param callsign may be null
 * @param claimedAffiliation what the sender says it is
 * @param provenance that of the channel on which it arrived
 */
public record ExternalContact(
    String uid,
    String callsign,
    Affiliation claimedAffiliation,
    DataProvenance provenance,
    Wgs84Position position,
    Instant receivedAt,
    Instant expiresAt) {

  public enum Affiliation {
    FRIEND,
    NEUTRAL,
    UNKNOWN,
    SUSPECT,
    HOSTILE
  }
}
