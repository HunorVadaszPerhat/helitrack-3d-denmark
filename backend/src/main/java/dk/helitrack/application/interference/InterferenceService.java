package dk.helitrack.application.interference;

import dk.helitrack.application.traffic.TrackStore;
import dk.helitrack.application.traffic.TrackedAircraft;
import dk.helitrack.domain.interference.InterferenceArea;
import dk.helitrack.domain.interference.InterferenceMonitor;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Feeds the current tracks to the {@link InterferenceMonitor} (Sub-Task 3.3.4). */
public final class InterferenceService {

  private static final Logger log = LoggerFactory.getLogger(InterferenceService.class);

  /**
   * Result of one round.
   *
   * @param evaluatedAt null before the first round
   */
  public record Status(Instant evaluatedAt, List<InterferenceArea> areas) {}

  private final TrackStore trackStore;
  private final Clock clock;
  private final InterferenceMonitor monitor = new InterferenceMonitor();
  private volatile Status status = new Status(null, List.of());

  public InterferenceService(TrackStore trackStore, Clock clock) {
    this.trackStore = Objects.requireNonNull(trackStore, "trackStore must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  /** Looks at the newest report of every track. Call this about once per second. */
  public synchronized void update() {
    Instant now = clock.instant();
    for (TrackedAircraft tracked : trackStore.findAll()) {
      monitor.observe(tracked.trackState().latestReport(), now);
    }
    List<InterferenceArea> before = status.areas;
    status = new Status(now, monitor.evaluate(now));

    for (InterferenceArea area : status.areas) {
      if (find(before, area) == null || find(before, area).suspicion() != area.suspicion()) {
        log.warn(
            "Suspected {} [{}] at {}-{} N, {}-{} E: {} aircraft lost integrity, {} jumped",
            area.suspicion(),
            area.provenance(),
            area.cell().south(),
            area.cell().north(),
            area.cell().west(),
            area.cell().east(),
            area.integrityDrops(),
            area.positionJumps());
      }
    }
    for (InterferenceArea area : before) {
      if (find(status.areas, area) == null) {
        log.info(
            "No more signs of {} [{}] at {}-{} N, {}-{} E; first seen {}",
            area.suspicion(),
            area.provenance(),
            area.cell().south(),
            area.cell().north(),
            area.cell().west(),
            area.cell().east(),
            area.since());
      }
    }
  }

  public Status status() {
    return status;
  }

  private static InterferenceArea find(List<InterferenceArea> areas, InterferenceArea wanted) {
    return areas.stream()
        .filter(
            area ->
                area.cell().equals(wanted.cell()) && area.provenance() == wanted.provenance())
        .findFirst()
        .orElse(null);
  }
}
