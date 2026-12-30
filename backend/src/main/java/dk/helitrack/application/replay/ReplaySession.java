package dk.helitrack.application.replay;

import dk.helitrack.domain.replay.RecordedSurveillanceEvent;
import dk.helitrack.domain.replay.ReplayChannelGuard;
import dk.helitrack.domain.replay.ReplayClock;
import dk.helitrack.domain.replay.ReplayEnvelope;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Isolated historical replay session owning its own {@link ReplayClock}, destination {@code
 * /topic/replay/<sessionId>}, and ordered event cursor (Sub-Task 3.1.1; {@code HT-RPL-01}).
 */
public final class ReplaySession {

  private final String sessionId;
  private final String destination;
  private final ReplayClock clock;
  private final List<RecordedSurveillanceEvent> events;
  private final ReplayPublisher publisher;
  private int cursor = 0;

  public ReplaySession(
      String sessionId,
      Instant windowStart,
      Instant windowEnd,
      List<RecordedSurveillanceEvent> events,
      ReplayPublisher publisher) {
    this.sessionId = Objects.requireNonNull(sessionId, "sessionId must not be null");
    this.destination = ReplayChannelGuard.sessionDestination(sessionId);
    this.clock = new ReplayClock(windowStart, windowEnd);
    this.events = List.copyOf(Objects.requireNonNull(events, "events must not be null"));
    this.publisher = new GuardedReplayPublisher(publisher);
  }

  public String sessionId() {
    return sessionId;
  }

  public String destination() {
    return destination;
  }

  public ReplayClock clock() {
    return clock;
  }

  public int totalEvents() {
    return events.size();
  }

  public int publishedCount() {
    return cursor;
  }

  /**
   * Advances this session's isolated clock to {@code targetTime} and publishes every recorded event
   * with {@code occurredAt <= targetTime} in exact chronological order to {@link #destination()}.
   */
  public synchronized List<ReplayEnvelope> publishUpTo(Instant targetTime) {
    Instant clamped = clock.seekTo(targetTime);
    List<ReplayEnvelope> emitted = new ArrayList<>();
    while (cursor < events.size()) {
      RecordedSurveillanceEvent next = events.get(cursor);
      if (next.occurredAt().isAfter(clamped)) {
        break;
      }
      long relativeOffsetMs = Duration.between(clock.windowStart(), next.occurredAt()).toMillis();
      ReplayEnvelope envelope =
          new ReplayEnvelope(
              sessionId,
              destination,
              true,
              next.occurredAt(),
              next.occurredAt(),
              Math.max(0L, relativeOffsetMs),
              next);
      publisher.publish(destination, envelope);
      emitted.add(envelope);
      cursor++;
    }
    return emitted;
  }

  /** Publishes all remaining events in the session window up to {@code windowEnd}. */
  public synchronized List<ReplayEnvelope> publishAll() {
    return publishUpTo(clock.windowEnd());
  }
}
