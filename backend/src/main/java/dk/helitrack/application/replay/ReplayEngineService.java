package dk.helitrack.application.replay;

import dk.helitrack.domain.release.ReleaseLabel;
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

  /**
   * Opens a new isolated replay session for recorded events in {@code [fromInclusive, toExclusive)}.
   *
   * @param clearance of the person who opens it. Events above it are not in the session, so neither
   *     are they in its counts, in the next alarm to jump to, or in an export (Sub-Task 3.6.3)
   */
  public ReplaySession openSession(
      Instant fromInclusive, Instant toExclusive, ReleaseLabel clearance) {
    Objects.requireNonNull(fromInclusive, "fromInclusive must not be null");
    Objects.requireNonNull(toExclusive, "toExclusive must not be null");
    if (!toExclusive.isAfter(fromInclusive)) {
      throw new IllegalArgumentException("toExclusive must be strictly after fromInclusive");
    }
    String sessionId = "rpl-" + UUID.randomUUID().toString().substring(0, 8);
    List<RecordedSurveillanceEvent> events =
        eventStore.findByTimeRange(fromInclusive, toExclusive).stream()
            .filter(event -> event.label().isReleasedTo(clearance))
            .toList();
    ReplaySession session =
        new ReplaySession(sessionId, fromInclusive, toExclusive, events, clearance, publisher);
    sessions.put(sessionId, session);
    return session;
  }

  /**
   * Empty also if the session was opened with a higher clearance, even if it has nothing restricted:
   * the difference would be an answer.
   */
  public Optional<ReplaySession> getSession(String sessionId, ReleaseLabel clearance) {
    return Optional.ofNullable(sessions.get(sessionId))
        .filter(session -> session.clearance().isReleasedTo(clearance));
  }

  public boolean closeSession(String sessionId) {
    return sessions.remove(sessionId) != null;
  }

  public int activeSessionCount() {
    return sessions.size();
  }
}
