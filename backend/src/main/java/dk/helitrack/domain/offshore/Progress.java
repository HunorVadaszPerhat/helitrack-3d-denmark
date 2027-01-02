package dk.helitrack.domain.offshore;

import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * How far an active flight has come, as reported by the crew (Sub-Task 3.5.2).
 *
 * @param reachedAt number of each stop that was reached, from 1, and when. A stop that was left out
 *     or never reported is missing, but later ones may be there
 * @param tookOffAt the last take-off, at the departure or from a stop on the way
 * @param lastReportAt when the crew was last heard, the take-off included
 * @param noContactSince the first unsuccessful attempt to call the aircraft after the last report, or
 *     null (Sub-Task 3.5.3)
 * @param onDeck landed at the last stop that was reached, and not yet off again
 * @param delay how much later than planned the next stops are expected; negative if earlier
 */
public record Progress(
    SortedMap<Integer, Instant> reachedAt,
    Instant tookOffAt,
    Instant lastReportAt,
    Instant noContactSince,
    boolean onDeck,
    boolean radarService,
    Duration delay) {

  public Progress {
    reachedAt = Collections.unmodifiableSortedMap(new TreeMap<>(reachedAt));
    if (tookOffAt == null || lastReportAt == null || delay == null) {
      throw new IllegalArgumentException("tookOffAt, lastReportAt and delay are required");
    }
  }

  static Progress start(Instant takeOff) {
    return new Progress(new TreeMap<>(), takeOff, takeOff, null, false, false, Duration.ZERO);
  }

  /** Number of the last stop that was reached, 0 before the first one. */
  public int reached() {
    return reachedAt.isEmpty() ? 0 : reachedAt.lastKey();
  }

  /** When the aircraft left the last known place behind. */
  public Instant legStart() {
    Instant last = reachedAt.isEmpty() ? tookOffAt : reachedAt.get(reachedAt.lastKey());
    return last.isAfter(tookOffAt) ? last : tookOffAt;
  }

  Progress heardAt(Instant time) {
    return new Progress(reachedAt, tookOffAt, time, null, onDeck, radarService, delay);
  }

  Progress reached(int stop, Instant time, boolean landed, Duration newDelay) {
    SortedMap<Integer, Instant> reached = new TreeMap<>(reachedAt);
    reached.put(stop, time);
    return new Progress(reached, tookOffAt, time, null, landed, radarService && !landed, newDelay);
  }

  Progress tookOff(Instant time) {
    return new Progress(reachedAt, time, time, null, false, false, delay);
  }

  Progress notReached(Instant time) {
    return noContactSince != null
        ? this
        : new Progress(reachedAt, tookOffAt, lastReportAt, time, onDeck, radarService, delay);
  }

  Progress withRadarService(boolean on) {
    return new Progress(reachedAt, tookOffAt, lastReportAt, noContactSince, onDeck, on, delay);
  }

  Progress withDelay(Duration newDelay) {
    return new Progress(
        reachedAt, tookOffAt, lastReportAt, noContactSince, onDeck, radarService, newDelay);
  }
}
