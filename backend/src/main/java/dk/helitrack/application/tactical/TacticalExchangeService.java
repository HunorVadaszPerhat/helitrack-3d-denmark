package dk.helitrack.application.tactical;

import dk.helitrack.application.traffic.TrackQuery;
import dk.helitrack.application.traffic.TrackQueryService;
import dk.helitrack.domain.release.ReleaseLabel;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentSkipListSet;

/** What goes out to other tactical systems and what came in from them (Sub-Task 3.3.5). */
public final class TacticalExchangeService {

  /** Keeps a faulty or hostile sender from filling the memory. */
  static final int MAX_CONTACTS = 500;

  private static final TrackQuery ALL_TRACKS =
      new TrackQuery(null, null, null, null, null, null, null);

  private final TrackQueryService trackQueryService;
  private final ReleasePolicy policy;
  private final boolean enabled;
  private final Clock clock;
  private final Map<String, ExternalContact> contacts = new HashMap<>();
  private final Set<String> clients = new ConcurrentSkipListSet<>();

  public TacticalExchangeService(
      TrackQueryService trackQueryService, ReleasePolicy policy, boolean enabled, Clock clock) {
    this.trackQueryService =
        Objects.requireNonNull(trackQueryService, "trackQueryService must not be null");
    this.policy = Objects.requireNonNull(policy, "policy must not be null");
    this.enabled = enabled;
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public boolean isEnabled() {
    return enabled;
  }

  public ReleasePolicy policy() {
    return policy;
  }

  /** The tracks that external systems may see right now. */
  public List<ReleasedTrack> releasedTracks() {
    return enabled
        ? policy.release(trackQueryService.query(ALL_TRACKS, ReleaseLabel.RESTRICTED).tracks())
        : List.of();
  }

  /** Remembers a contact until it expires. Returns false if there is no room for it. */
  public boolean receive(ExternalContact contact) {
    synchronized (contacts) {
      removeExpired();
      if (contacts.size() >= MAX_CONTACTS && !contacts.containsKey(contact.uid())) {
        return false;
      }
      contacts.put(contact.uid(), contact);
      return true;
    }
  }

  public List<ExternalContact> contacts() {
    synchronized (contacts) {
      removeExpired();
      return contacts.values().stream()
          .sorted(Comparator.comparing(ExternalContact::uid))
          .toList();
    }
  }

  public void clientConnected(String client) {
    clients.add(client);
  }

  public void clientDisconnected(String client) {
    clients.remove(client);
  }

  public List<String> clients() {
    return List.copyOf(clients);
  }

  private void removeExpired() {
    Instant now = clock.instant();
    contacts.values().removeIf(contact -> !contact.expiresAt().isAfter(now));
  }
}
