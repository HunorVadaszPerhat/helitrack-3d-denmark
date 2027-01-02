package dk.helitrack.application.offshore;

import dk.helitrack.application.traffic.TrackStore;
import dk.helitrack.application.traffic.TrackedAircraft;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.TrackFreshness;
import dk.helitrack.domain.model.TrackState;
import dk.helitrack.domain.offshore.OffshoreFlight;
import dk.helitrack.domain.release.ReleaseLabel;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/** Finds the aircraft of an offshore flight in the air picture (Sub-Task 3.5.2). */
final class FlightTracks {

  private FlightTracks() {}

  /**
   * The newest position of the one aircraft with this callsign. A simulated aircraft never answers
   * for a real flight, nor the other way round (Design Rule 6).
   *
   * @param clearance only these aircraft count, also for the question whether there is just one
   */
  static Optional<PositionReport> lastSeen(
      TrackStore tracks, ReleaseLabel clearance, OffshoreFlight flight, Instant now) {
    List<TrackState> matching =
        tracks.findAll(clearance).stream()
            .map(TrackedAircraft::trackState)
            .filter(track -> flight.plan().callsign().equals(track.lastKnownCallsign()))
            .filter(track -> track.source().provenance() == flight.plan().provenance())
            .filter(track -> track.freshnessAt(now) == TrackFreshness.FRESH)
            .toList();
    if (matching.stream().map(TrackState::icao24).distinct().count() != 1) {
      return Optional.empty();
    }
    return matching.stream()
        .max(Comparator.comparing(TrackState::lastPositionTime))
        .map(TrackState::latestReport);
  }
}
