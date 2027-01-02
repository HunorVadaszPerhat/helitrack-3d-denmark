package dk.helitrack.application.interference;

import dk.helitrack.application.traffic.TrackStore;
import dk.helitrack.application.traffic.TrackedAircraft;
import dk.helitrack.domain.interference.InterferenceArea;
import dk.helitrack.domain.interference.InterferenceMonitor;
import dk.helitrack.domain.release.ReleaseLabel;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Feeds the current tracks to the {@link InterferenceMonitor} (Sub-Task 3.3.4).
 *
 * <p>Each clearance has a monitor of its own. Two aircraft make a suspicion, so for somebody who may
 * see only one of them there is none (Sub-Task 3.6.3).
 */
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
  private final Map<ReleaseLabel, InterferenceMonitor> monitors = new EnumMap<>(ReleaseLabel.class);
  private final Map<ReleaseLabel, Status> statuses = new ConcurrentHashMap<>();

  public InterferenceService(TrackStore trackStore, Clock clock) {
    this.trackStore = Objects.requireNonNull(trackStore, "trackStore must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    for (ReleaseLabel clearance : ReleaseLabel.values()) {
      monitors.put(clearance, new InterferenceMonitor());
      statuses.put(clearance, new Status(null, List.of()));
    }
  }

  /** Looks at the newest report of every track. Call this about once per second. */
  public synchronized void update() {
    Instant now = clock.instant();
    List<InterferenceArea> before = status(ReleaseLabel.RESTRICTED).areas;
    monitors.forEach(
        (clearance, monitor) -> {
          for (TrackedAircraft tracked : trackStore.findAll(clearance)) {
            monitor.observe(tracked.trackState().latestReport(), now);
          }
          statuses.put(clearance, new Status(now, monitor.evaluate(now)));
        });
    List<InterferenceArea> after = status(ReleaseLabel.RESTRICTED).areas;

    for (InterferenceArea area : after) {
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
      if (find(after, area) == null) {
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

  public Status status(ReleaseLabel clearance) {
    return statuses.get(clearance);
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
