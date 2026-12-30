package dk.helitrack.application.replay;

import dk.helitrack.domain.replay.RecordedSurveillanceEvent;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Application service opening, stepping, and closing isolated historical replay sessions
 * (Sub-Task 3.1.1; {@code HT-RPL-01}).
 */
public class ReplayEngineService {

  private final RecordedEventStore eventStore;
  private final ReplayPublisher publisher;
  private final Map<String, ReplaySession> sessions = new ConcurrentHashMap<>();

  public ReplayEngineService(RecordedEventStore eventStore, ReplayPublisher publisher) {
    this.eventStore = Objects.requireNonNull(eventStore, "eventStore must not be null");
    this.publisher = new GuardedReplayPublisher(publisher);
  }

  /** Opens a new isolated replay session for recorded events in {@code [fromInclusive, toExclusive)}. */
  public ReplaySession openSession(Instant fromInclusive, Instant toExclusive) {
    Objects.requireNonNull(fromInclusive, "fromInclusive must not be null");
    Objects.requireNonNull(toExclusive, "toExclusive must not be null");
    if (!toExclusive.isAfter(fromInclusive)) {
      throw new IllegalArgumentException("toExclusive must be strictly after fromInclusive");
    }
    String sessionId = "rpl-" + UUID.randomUUID().toString().substring(0, 8);
    List<RecordedSurveillanceEvent> events = eventStore.findByTimeRange(fromInclusive, toExclusive);
    ReplaySession session =
        new ReplaySession(sessionId, fromInclusive, toExclusive, events, publisher);
    sessions.put(sessionId, session);
    return session;
  }

  public Optional<ReplaySession> getSession(String sessionId) {
    return Optional.ofNullable(sessions.get(sessionId));
  }

  public boolean closeSession(String sessionId) {
    return sessions.remove(sessionId) != null;
  }

  public int activeSessionCount() {
    return sessions.size();
  }
}
