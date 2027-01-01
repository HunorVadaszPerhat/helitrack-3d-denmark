package dk.helitrack.application.traffic;

import dk.helitrack.domain.classification.AircraftClassification;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.model.TrackState;
import dk.helitrack.domain.model.TrackUpdateResult;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Thread-safe in-memory {@link TrackStore} keyed by {@code (icao24, source)} so live, simulated,
 * and replay tracks never overwrite one another (Design Rule 6, Sub-Task 1.5.1).
 */
public final class InMemoryTrackStore implements TrackStore {

  private final ConcurrentHashMap<TrackKey, TrackedAircraft> tracks = new ConcurrentHashMap<>();

  @Override
  public TrackUpdateResult upsert(PositionReport report, AircraftClassification classification) {
    Objects.requireNonNull(report, "report must not be null");
    TrackKey key = new TrackKey(report.icao24(), report.source());
    AtomicReference<TrackUpdateResult> outcomeRef = new AtomicReference<>();

    tracks.compute(
        key,
        (ignored, existing) -> {
          if (existing == null) {
            TrackState initialized = TrackState.initialize(report);
            outcomeRef.set(
                new TrackUpdateResult(initialized, dk.helitrack.domain.model.UpdateOutcome.ACCEPTED));
            return new TrackedAircraft(initialized, classification);
          }
          TrackUpdateResult result = existing.trackState().apply(report);
          outcomeRef.set(result);
          AircraftClassification effectiveClass =
              classification != null ? classification : existing.classification();
          return new TrackedAircraft(result.state(), effectiveClass);
        });

    return outcomeRef.get();
  }

  @Override
  public List<TrackedAircraft> findAll() {
    return List.copyOf(tracks.values());
  }

  @Override
  public int removeOlderThan(SurveillanceSource source, Instant cutoff) {
    Objects.requireNonNull(source, "source must not be null");
    Objects.requireNonNull(cutoff, "cutoff must not be null");
    int removed = 0;
    for (Map.Entry<TrackKey, TrackedAircraft> entry : tracks.entrySet()) {
      boolean expired =
          entry.getKey().source().equals(source)
              && entry.getValue().trackState().lastPositionTime().isBefore(cutoff);
      // The two-argument remove keeps a track that was updated since it was read.
      if (expired && tracks.remove(entry.getKey(), entry.getValue())) {
        removed++;
      }
    }
    return removed;
  }

  @Override
  public int size() {
    return tracks.size();
  }

  @Override
  public void clear() {
    tracks.clear();
  }

  private record TrackKey(Icao24 icao24, SurveillanceSource source) {}
}
