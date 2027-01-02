package dk.helitrack.application.replay;

import dk.helitrack.domain.release.ReleaseLabel;
import dk.helitrack.domain.replay.RecordedEventType;
import dk.helitrack.domain.replay.RecordedSurveillanceEvent;
import dk.helitrack.domain.replay.ReplayChannelGuard;
import dk.helitrack.domain.replay.ReplayClock;
import dk.helitrack.domain.replay.ReplayEnvelope;
import dk.helitrack.domain.replay.ReplayScrubSnapshot;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Isolated historical replay session owning its own {@link ReplayClock}, destination {@code
 * /topic/replay/<sessionId>}, periodic state checkpoints for {@code <= 500 ms} 6-hour scrubbing,
 * and pre-indexed alert jumping (Sub-Tasks 3.1.1 & 3.1.2; {@code HT-RPL-01}).
 */
public final class ReplaySession {

  private static final int CHECKPOINT_INTERVAL = 2000;

  private final String sessionId;
  private final String destination;
  private final ReplayClock clock;
  private final List<RecordedSurveillanceEvent> events;
  private final List<RecordedSurveillanceEvent> alerts;
  private final List<Map<String, RecordedSurveillanceEvent>> checkpoints;
  private final ReplayPublisher publisher;
  private final ReleaseLabel clearance;
  private int cursor = 0;

  public ReplaySession(
      String sessionId,
      Instant windowStart,
      Instant windowEnd,
      List<RecordedSurveillanceEvent> events,
      ReleaseLabel clearance,
      ReplayPublisher publisher) {
    this.sessionId = Objects.requireNonNull(sessionId, "sessionId must not be null");
    this.destination = ReplayChannelGuard.sessionDestination(sessionId);
    this.clock = new ReplayClock(windowStart, windowEnd);
    this.events = List.copyOf(Objects.requireNonNull(events, "events must not be null"));
    this.publisher = new GuardedReplayPublisher(publisher);
    this.clearance = Objects.requireNonNull(clearance, "clearance must not be null");
    if (!label().isReleasedTo(clearance)) {
      throw new IllegalArgumentException("The session has events above the clearance " + clearance);
    }

    List<RecordedSurveillanceEvent> alertList = new ArrayList<>();
    List<Map<String, RecordedSurveillanceEvent>> cpList = new ArrayList<>();
    Map<String, RecordedSurveillanceEvent> runningPositions = new HashMap<>();

    cpList.add(Map.of()); // checkpoint 0 = before index 0
    for (int i = 0; i < this.events.size(); i++) {
      RecordedSurveillanceEvent evt = this.events.get(i);
      if (evt.type() == RecordedEventType.ALERT_EVENT) {
        alertList.add(evt);
      } else {
        runningPositions.put(evt.subjectId(), evt);
      }
      if ((i + 1) % CHECKPOINT_INTERVAL == 0) {
        cpList.add(Map.copyOf(runningPositions));
      }
    }
    this.alerts = List.copyOf(alertList);
    this.checkpoints = List.copyOf(cpList);
  }

  public String sessionId() {
    return sessionId;
  }

  public String destination() {
    return destination;
  }

  /** What the events were chosen for. There may be more above it, and the session does not tell. */
  public ReleaseLabel clearance() {
    return clearance;
  }

  /** The highest label of its events (Sub-Task 3.6.3). */
  public ReleaseLabel label() {
    return ReleaseLabel.highest(events.stream().map(RecordedSurveillanceEvent::label).toList());
  }

  public ReplayClock clock() {
    return clock;
  }

  public int totalEvents() {
    return events.size();
  }

  /** Returns the immutable chronological list of recorded events in this session. */
  public List<RecordedSurveillanceEvent> recordedEvents() {
    return events;
  }

  public int totalAlerts() {
    return alerts.size();
  }

  public int publishedCount() {
    return cursor;
  }

  public synchronized void play(double speed) {
    clock.play(speed);
  }

  public synchronized void pause() {
    clock.pause();
  }

  public synchronized void setSpeed(double speed) {
    clock.setSpeed(speed);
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

  /**
   * Scrubs forwards or backwards to any timestamp in the recording window in {@code O(log N +
   * CHECKPOINT_INTERVAL)} time, repositioning the session clock and cursor and returning the
   * complete reconstructed air picture and alerts up to {@code targetTime} (Sub-Task 3.1.2).
   */
  public synchronized ReplayScrubSnapshot scrubTo(Instant targetTime) {
    Instant clamped = clock.seekTo(targetTime);
    int newCursor = upperBoundEventIndex(clamped);
    this.cursor = newCursor;

    int cpIdx = newCursor / CHECKPOINT_INTERVAL;
    int startIdx = cpIdx * CHECKPOINT_INTERVAL;
    Map<String, RecordedSurveillanceEvent> positions = new HashMap<>(checkpoints.get(cpIdx));
    for (int i = startIdx; i < newCursor; i++) {
      RecordedSurveillanceEvent evt = events.get(i);
      if (evt.type() != RecordedEventType.ALERT_EVENT) {
        positions.put(evt.subjectId(), evt);
      }
    }

    int alertEnd = upperBoundAlertIndex(clamped);
    List<RecordedSurveillanceEvent> alertsSoFar = alerts.subList(0, alertEnd);
    Optional<Instant> nextAlertAt =
        alertEnd < alerts.size() ? Optional.of(alerts.get(alertEnd).occurredAt()) : Optional.empty();

    return new ReplayScrubSnapshot(
        sessionId, clamped, newCursor, positions, alertsSoFar, nextAlertAt, true);
  }

  /**
   * Jumps the replay clock directly to the next recorded {@code ALERT_EVENT} strictly after the
   * current clock time and returns the scrubbed snapshot at that alert (Sub-Task 3.1.2).
   */
  public synchronized Optional<ReplayScrubSnapshot> jumpToNextAlert() {
    int nextIdx = upperBoundAlertIndex(clock.currentTime());
    if (nextIdx >= alerts.size()) {
      return Optional.empty();
    }
    return Optional.of(scrubTo(alerts.get(nextIdx).occurredAt()));
  }

  /** Returns the first index {@code i} where {@code events.get(i).occurredAt() > target}. */
  private int upperBoundEventIndex(Instant target) {
    int lo = 0;
    int hi = events.size();
    while (lo < hi) {
      int mid = (lo + hi) >>> 1;
      if (!events.get(mid).occurredAt().isAfter(target)) {
        lo = mid + 1;
      } else {
        hi = mid;
      }
    }
    return lo;
  }

  /** Returns the first index {@code i} where {@code alerts.get(i).occurredAt() > target}. */
  private int upperBoundAlertIndex(Instant target) {
    int lo = 0;
    int hi = alerts.size();
    while (lo < hi) {
      int mid = (lo + hi) >>> 1;
      if (!alerts.get(mid).occurredAt().isAfter(target)) {
        lo = mid + 1;
      } else {
        hi = mid;
      }
    }
    return lo;
  }
}
