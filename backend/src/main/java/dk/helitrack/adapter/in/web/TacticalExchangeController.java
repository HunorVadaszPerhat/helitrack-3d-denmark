package dk.helitrack.adapter.in.web;

import dk.helitrack.application.tactical.ExternalContact;
import dk.helitrack.application.tactical.ReleasedTrack;
import dk.helitrack.application.tactical.TacticalExchangeService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Shows the operator what leaves HeliTrack, to whom, and what came in (Sub-Task 3.3.5). */
@RestController
@RequestMapping("/api/v1/tactical")
public class TacticalExchangeController {

  private final TacticalExchangeService exchange;
  private final Clock clock;

  public TacticalExchangeController(TacticalExchangeService exchange, Clock clock) {
    this.exchange = Objects.requireNonNull(exchange, "exchange must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public record TacticalExchangeStatus(
      boolean enabled,
      String provenance,
      List<String> releasedIdentities,
      List<ReleasedTrackView> releasedTracks,
      List<String> clients,
      List<ExternalContactView> contacts) {}

  public record ReleasedTrackView(int systemTrackNumber, String icao24, String callsign) {
    static ReleasedTrackView from(ReleasedTrack track) {
      return new ReleasedTrackView(track.systemTrackNumber(), track.icao24(), track.callsign());
    }
  }

  public record ExternalContactView(
      String uid,
      String callsign,
      String claimedAffiliation,
      String provenance,
      double latitude,
      double longitude,
      long ageSeconds) {
    static ExternalContactView from(ExternalContact contact, Instant now) {
      return new ExternalContactView(
          contact.uid(),
          contact.callsign(),
          contact.claimedAffiliation().name(),
          contact.provenance().name(),
          contact.position().latitudeDegrees(),
          contact.position().longitudeDegrees(),
          Math.max(0, Duration.between(contact.receivedAt(), now).toSeconds()));
    }
  }

  @GetMapping
  public TacticalExchangeStatus status() {
    Instant now = clock.instant();
    return new TacticalExchangeStatus(
        exchange.isEnabled(),
        exchange.policy().provenance().name(),
        exchange.policy().identities().stream().sorted().map(Enum::name).toList(),
        exchange.releasedTracks().stream().map(ReleasedTrackView::from).toList(),
        exchange.clients(),
        exchange.contacts().stream().map(c -> ExternalContactView.from(c, now)).toList());
  }
}
