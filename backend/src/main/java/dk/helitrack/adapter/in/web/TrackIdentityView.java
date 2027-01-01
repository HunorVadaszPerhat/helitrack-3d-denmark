package dk.helitrack.adapter.in.web;

import dk.helitrack.domain.airpicture.TrackIdentity;
import java.time.Instant;

/** Identity of a track with its reason (Sub-Task 3.3.3). */
public record TrackIdentityView(
    String identity, String setBy, String reason, String operatorId, Instant since) {

  static TrackIdentityView from(TrackIdentity identity) {
    return new TrackIdentityView(
        identity.identity().name(),
        identity.setBy().name(),
        identity.reason(),
        identity.operatorId(),
        identity.since());
  }
}
