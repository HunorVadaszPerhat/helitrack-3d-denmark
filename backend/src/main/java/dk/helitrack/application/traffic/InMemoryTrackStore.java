package dk.helitrack.application.traffic;

import dk.helitrack.domain.airpicture.SensorPlot;
import dk.helitrack.domain.airpicture.SensorProfile;
import dk.helitrack.domain.airpicture.SystemTrack;
import dk.helitrack.domain.airpicture.TrackCorrelator;
import dk.helitrack.domain.classification.AircraftClassification;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.model.TrackState;
import dk.helitrack.domain.model.TrackUpdateResult;
import dk.helitrack.domain.model.UpdateOutcome;
import dk.helitrack.domain.release.AircraftLabels;
import dk.helitrack.domain.release.ReleaseLabel;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Thread-safe in-memory {@link TrackStore} keyed by {@code (icao24, source)} so live, simulated,
 * and replay tracks never overwrite one another (Design Rule 6, Sub-Task 1.5.1).
 *
 * <p>Each source keeps its own entry. The system track number, from {@link TrackCorrelator}, tells
 * which entries are the same aircraft (Sub-Task 3.3.1, {@code HT-RAP-01}); {@link #systemTracks}
 * holds their common, fused position (Sub-Task 3.3.2).
 */
public final class InMemoryTrackStore implements TrackStore {

  private final ConcurrentHashMap<TrackKey, TrackedAircraft> tracks = new ConcurrentHashMap<>();
  private final TrackCorrelator correlator;
  private final AircraftLabels labels;

  public InMemoryTrackStore() {
    this(Clock.systemUTC());
  }

  /** With open aircraft only. */
  public InMemoryTrackStore(Clock clock) {
    this(clock, new AircraftLabels(Set.of()));
  }

  public InMemoryTrackStore(Clock clock, AircraftLabels labels) {
    this.labels = Objects.requireNonNull(labels, "labels must not be null");
    this.correlator =
        new TrackCorrelator(
            clock,
            sensor -> SensorProfile.adsb(),
            address -> labels.of(address) == ReleaseLabel.OPEN);
  }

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
                new TrackUpdateResult(initialized, UpdateOutcome.ACCEPTED));
            return new TrackedAircraft(
                initialized,
                classification,
                systemTrackNumber(report),
                labels.of(report.icao24()));
          }
          TrackUpdateResult result = existing.trackState().apply(report);
          outcomeRef.set(result);
          AircraftClassification effectiveClass =
              classification != null ? classification : existing.classification();
          // A late or duplicate report says nothing new about where the aircraft is.
          int number =
              result.outcome() == UpdateOutcome.ACCEPTED
                  ? systemTrackNumber(report)
                  : existing.systemTrackNumber();
          return new TrackedAircraft(result.state(), effectiveClass, number, existing.label());
        });

    return outcomeRef.get();
  }

  @Override
  public List<TrackedAircraft> findAll(ReleaseLabel clearance) {
    return tracks.values().stream()
        .filter(track -> track.label().isReleasedTo(clearance))
        .toList();
  }

  @Override
  public List<SystemTrack> systemTracks(ReleaseLabel clearance) {
    return correlator.tracks().stream()
        .filter(
            track ->
                track.icao24().map(labels::of).orElse(ReleaseLabel.RESTRICTED)
                    .isReleasedTo(clearance))
        .toList();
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

  private int systemTrackNumber(PositionReport report) {
    // Every position report has an ICAO address, and an address always gets a number.
    return correlator.correlate(SensorPlot.from(report)).systemTrackNumber().orElseThrow();
  }

  private record TrackKey(Icao24 icao24, SurveillanceSource source) {}
}
