package dk.helitrack.application.live;

import dk.helitrack.application.live.LiveTrackMessages.DeltaType;
import dk.helitrack.application.live.LiveTrackMessages.LiveResumeResponse;
import dk.helitrack.application.live.LiveTrackMessages.LiveTrackDelta;
import dk.helitrack.application.live.LiveTrackMessages.LiveTrackItem;
import dk.helitrack.application.live.LiveTrackMessages.LiveTrackSnapshot;
import dk.helitrack.application.live.LiveTrackMessages.ResumeMode;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Service;

/**
 * Authoritative per-region live air picture maintaining strictly monotonic delta sequence numbers,
 * atomic snapshot capture, and a bounded delta replay buffer for reconnect gap recovery (Sub-Tasks
 * 2.3.1 &amp; 2.3.3, ADR-0008, {@code HT-LIV-03}).
 */
@Service
public class LiveAirspacePicture {

  /** Maximum number of recent deltas kept per region for fast gap-only reconnect replay. */
  public static final int DEFAULT_REPLAY_BUFFER_SIZE = 500;

  private final EnumMap<AirspaceRegion, RegionState> regions = new EnumMap<>(AirspaceRegion.class);
  private final Clock clock;

  public LiveAirspacePicture() {
    this(DEFAULT_REPLAY_BUFFER_SIZE);
  }

  public LiveAirspacePicture(int replayBufferSize) {
    if (replayBufferSize < 1) {
      throw new IllegalArgumentException("replayBufferSize must be >= 1");
    }
    this.clock = Clock.systemUTC();
    for (AirspaceRegion region : AirspaceRegion.values()) {
      regions.put(region, new RegionState(region, replayBufferSize));
    }
  }

  /**
   * Applies an aircraft track update across all matching regions (and emits a {@code REMOVE} delta
   * for any region the aircraft just exited).
   */
  public List<LiveTrackDelta> applyUpsert(LiveTrackItem item) {
    Objects.requireNonNull(item, "item must not be null");
    Instant now = Instant.now(clock);
    List<LiveTrackDelta> emitted = new ArrayList<>();

    for (AirspaceRegion region : AirspaceRegion.values()) {
      RegionState state = regions.get(region);
      boolean inside = region.contains(item.latitude(), item.longitude());
      LiveTrackDelta delta = state.applyUpsertOrExit(item, inside, now);
      if (delta != null) {
        emitted.add(delta);
      }
    }
    return List.copyOf(emitted);
  }

  /** Removes a track from every region currently holding it, returning numbered {@code REMOVE} deltas. */
  public List<LiveTrackDelta> applyRemove(String trackKey) {
    Objects.requireNonNull(trackKey, "trackKey must not be null");
    Instant now = Instant.now(clock);
    List<LiveTrackDelta> emitted = new ArrayList<>();

    for (AirspaceRegion region : AirspaceRegion.values()) {
      LiveTrackDelta delta = regions.get(region).applyRemove(trackKey, now);
      if (delta != null) {
        emitted.add(delta);
      }
    }
    return List.copyOf(emitted);
  }

  /** Atomically captures the complete picture and current sequence number for {@code region}. */
  public LiveTrackSnapshot snapshot(AirspaceRegion region) {
    Objects.requireNonNull(region, "region must not be null");
    return regions.get(region).snapshot(Instant.now(clock));
  }

  /**
   * Resumes a reconnecting client from {@code lastSeenSequence}: returns the exact missing deltas
   * when still inside the replay window, or falls back to a fresh atomic snapshot ({@code
   * HT-LIV-03}).
   */
  public LiveResumeResponse resume(AirspaceRegion region, long lastSeenSequence) {
    Objects.requireNonNull(region, "region must not be null");
    return regions.get(region).resume(lastSeenSequence, Instant.now(clock));
  }

  /** Resets all regions to empty state at sequence 0 (primarily for clean test isolation). */
  public void clear() {
    for (RegionState state : regions.values()) {
      state.clear();
    }
  }

  private static final class RegionState {
    private final AirspaceRegion region;
    private final int replayBufferSize;
    private final Map<String, LiveTrackItem> tracks = new LinkedHashMap<>();
    private final Deque<LiveTrackDelta> history = new ArrayDeque<>();
    private long sequence = 0L;

    RegionState(AirspaceRegion region, int replayBufferSize) {
      this.region = region;
      this.replayBufferSize = replayBufferSize;
    }

    synchronized LiveTrackDelta applyUpsertOrExit(
        LiveTrackItem item, boolean inside, Instant now) {
      if (inside) {
        tracks.put(item.trackKey(), item);
        return recordDelta(DeltaType.UPSERT, item.trackKey(), item, now);
      }
      if (tracks.remove(item.trackKey()) != null) {
        return recordDelta(DeltaType.REMOVE, item.trackKey(), null, now);
      }
      return null;
    }

    synchronized LiveTrackDelta applyRemove(String trackKey, Instant now) {
      if (tracks.remove(trackKey) != null) {
        return recordDelta(DeltaType.REMOVE, trackKey, null, now);
      }
      return null;
    }

    private LiveTrackDelta recordDelta(
        DeltaType type, String trackKey, LiveTrackItem item, Instant now) {
      sequence++;
      LiveTrackDelta delta = new LiveTrackDelta(region.id(), sequence, type, trackKey, item, now);
      if (history.size() >= replayBufferSize) {
        history.removeFirst();
      }
      history.addLast(delta);
      return delta;
    }

    synchronized LiveTrackSnapshot snapshot(Instant now) {
      List<LiveTrackItem> ordered =
          tracks.values().stream()
              .sorted(Comparator.comparing(LiveTrackItem::trackKey))
              .toList();
      return new LiveTrackSnapshot(region.id(), sequence, now, ordered);
    }

    synchronized LiveResumeResponse resume(long lastSeenSequence, Instant now) {
      if (lastSeenSequence < 0L || lastSeenSequence > sequence) {
        // Invalid sequence or server restarted at a lower sequence -> full snapshot required.
        return new LiveResumeResponse(
            region.id(), ResumeMode.SNAPSHOT, snapshot(now), List.of(), sequence);
      }
      if (lastSeenSequence == sequence) {
        return new LiveResumeResponse(region.id(), ResumeMode.DELTAS, null, List.of(), sequence);
      }

      LiveTrackDelta oldest = history.peekFirst();
      if (oldest == null || lastSeenSequence < oldest.sequence() - 1L) {
        // Gap exceeded replay buffer -> full snapshot fallback guarantees zero missing aircraft.
        return new LiveResumeResponse(
            region.id(), ResumeMode.SNAPSHOT, snapshot(now), List.of(), sequence);
      }

      List<LiveTrackDelta> missing = new ArrayList<>();
      for (LiveTrackDelta delta : history) {
        if (delta.sequence() > lastSeenSequence) {
          missing.add(delta);
        }
      }
      return new LiveResumeResponse(
          region.id(), ResumeMode.DELTAS, null, List.copyOf(missing), sequence);
    }

    synchronized void clear() {
      tracks.clear();
      history.clear();
      sequence = 0L;
    }
  }
}
