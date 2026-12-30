package dk.helitrack.application.live;

import dk.helitrack.application.live.LiveTrackMessages.DeltaType;
import dk.helitrack.application.live.LiveTrackMessages.LiveTrackDelta;
import dk.helitrack.application.live.LiveTrackMessages.LiveTrackItem;
import dk.helitrack.application.live.LiveTrackMessages.LiveTrackSnapshot;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Service;

/**
 * Authoritative per-region live air picture maintaining strictly monotonic delta sequence numbers
 * and atomic snapshot capture (Sub-Task 2.3.1, ADR-0008).
 *
 * <p>Guarantees that a client subscribing mid-stream (taking a snapshot at sequence {@code S} and
 * applying only buffered deltas with {@code sequence > S}) converges to the exact same picture as
 * a client that subscribed from sequence {@code 0}.
 */
@Service
public class LiveAirspacePicture {

  private final EnumMap<AirspaceRegion, RegionState> regions = new EnumMap<>(AirspaceRegion.class);
  private final Clock clock;

  public LiveAirspacePicture() {
    this.clock = Clock.systemUTC();
    for (AirspaceRegion region : AirspaceRegion.values()) {
      regions.put(region, new RegionState(region));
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

  /** Resets all regions to empty state at sequence 0 (primarily for clean test isolation). */
  public void clear() {
    for (RegionState state : regions.values()) {
      state.clear();
    }
  }

  private static final class RegionState {
    private final AirspaceRegion region;
    private final Map<String, LiveTrackItem> tracks = new LinkedHashMap<>();
    private long sequence = 0L;

    RegionState(AirspaceRegion region) {
      this.region = region;
    }

    synchronized LiveTrackDelta applyUpsertOrExit(
        LiveTrackItem item, boolean inside, Instant now) {
      if (inside) {
        tracks.put(item.trackKey(), item);
        sequence++;
        return new LiveTrackDelta(
            region.id(), sequence, DeltaType.UPSERT, item.trackKey(), item, now);
      }
      if (tracks.remove(item.trackKey()) != null) {
        sequence++;
        return new LiveTrackDelta(
            region.id(), sequence, DeltaType.REMOVE, item.trackKey(), null, now);
      }
      return null;
    }

    synchronized LiveTrackDelta applyRemove(String trackKey, Instant now) {
      if (tracks.remove(trackKey) != null) {
        sequence++;
        return new LiveTrackDelta(region.id(), sequence, DeltaType.REMOVE, trackKey, null, now);
      }
      return null;
    }

    synchronized LiveTrackSnapshot snapshot(Instant now) {
      List<LiveTrackItem> ordered =
          tracks.values().stream()
              .sorted(Comparator.comparing(LiveTrackItem::trackKey))
              .toList();
      return new LiveTrackSnapshot(region.id(), sequence, now, ordered);
    }

    synchronized void clear() {
      tracks.clear();
      sequence = 0L;
    }
  }
}
