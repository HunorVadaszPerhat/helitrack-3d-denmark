package dk.helitrack.application.tactical;

import dk.helitrack.application.traffic.TrackQueryService.TrackSnapshot;
import dk.helitrack.domain.airpicture.Identity;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.TrackFreshness;
import dk.helitrack.domain.release.ReleaseLabel;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BinaryOperator;

/**
 * Decides which tracks may leave HeliTrack (Sub-Task 3.3.5, {@code HT-RAP-03}). What is not
 * explicitly allowed is not released. What is not open never leaves, whatever the settings say
 * (Sub-Task 3.6.3).
 *
 * @param provenance the only kind of data that is released. Live and simulated tracks never share a
 *     channel (Design Rule 6).
 * @param identities identities that are released; none if empty
 * @param withheld aircraft that are never released, whatever their identity
 */
public record ReleasePolicy(
    DataProvenance provenance, Set<Identity> identities, Set<Icao24> withheld) {

  public ReleasePolicy {
    Objects.requireNonNull(provenance, "provenance must not be null");
    if (provenance == DataProvenance.REPLAY) {
      throw new IllegalArgumentException("Replayed tracks are never released");
    }
    identities = Set.copyOf(identities);
    withheld = Set.copyOf(withheld);
  }

  /** Returns the tracks that may leave, one for each aircraft, in the order of their numbers. */
  public List<ReleasedTrack> release(Collection<TrackSnapshot> tracks) {
    TreeMap<Integer, TrackSnapshot> released = new TreeMap<>();
    for (TrackSnapshot track : tracks) {
      if (allows(track)) {
        // Each sensor has an entry of its own for an aircraft; the newest speaks for all.
        released.merge(
            track.systemTrackNumber(),
            track,
            BinaryOperator.minBy(Comparator.comparingLong(TrackSnapshot::dataAgeSeconds)));
      }
    }
    return released.values().stream().map(ReleasedTrack::new).toList();
  }

  private boolean allows(TrackSnapshot track) {
    return track.label() == ReleaseLabel.OPEN
        && track.provenance() == provenance
        && track.identity().since() != null // Until then, UNKNOWN only means "not looked at yet".
        && identities.contains(track.identity().identity())
        && !withheld.contains(Icao24.of(track.icao24()))
        && track.freshness() == TrackFreshness.FRESH
        && track.fused() != null;
  }
}
