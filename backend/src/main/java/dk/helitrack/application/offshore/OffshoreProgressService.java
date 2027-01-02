package dk.helitrack.application.offshore;

import dk.helitrack.application.traffic.TrackStore;
import dk.helitrack.application.traffic.TrackedAircraft;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.TrackFreshness;
import dk.helitrack.domain.model.TrackState;
import dk.helitrack.domain.offshore.AlertingRules;
import dk.helitrack.domain.offshore.AlertingRules.Assessment;
import dk.helitrack.domain.offshore.FlightMonitor;
import dk.helitrack.domain.offshore.FlightMonitor.ExpectedCall;
import dk.helitrack.domain.offshore.FlightMonitor.Fix;
import dk.helitrack.domain.offshore.FlightMonitor.PointOfNoReturn;
import dk.helitrack.domain.offshore.FlightMonitor.TrackEstimate;
import dk.helitrack.domain.offshore.OffshoreFlight;
import dk.helitrack.domain.offshore.OffshoreFlight.Status;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Follows active offshore flights, with the help of the air picture (Sub-Task 3.5.2). */
public final class OffshoreProgressService {

  /** Whether the air picture can check the estimate of the crew. */
  public enum TrackCheck {
    /** There is an estimate to compare with. */
    ESTIMATED,
    /** No current track has this callsign, or several aircraft use it. */
    NO_TRACK,
    /** The aircraft is slow, or does not fly towards the next place. */
    NOT_APPROACHING,
    ON_DECK
  }

  /**
   * @param nextCall null unless the flight is active, like everything else but the point of no return
   * @param untilCall time left until the next call; negative if it is overdue
   * @param alerting phases that have started, and the next one (Sub-Task 3.5.3)
   * @param trackEstimate null unless {@link TrackCheck#ESTIMATED}
   * @param pointOfNoReturn null if it cannot be calculated
   */
  public record View(
      ExpectedCall nextCall,
      Duration untilCall,
      Assessment alerting,
      TrackCheck trackCheck,
      TrackEstimate trackEstimate,
      PointOfNoReturn pointOfNoReturn) {}

  private final TrackStore tracks;
  private final FlightMonitor monitor;
  private final AlertingRules alerting;
  private final Clock clock;

  public OffshoreProgressService(
      TrackStore tracks, FlightMonitor monitor, AlertingRules alerting, Clock clock) {
    this.tracks = Objects.requireNonNull(tracks, "tracks must not be null");
    this.monitor = Objects.requireNonNull(monitor, "monitor must not be null");
    this.alerting = Objects.requireNonNull(alerting, "alerting must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public View view(OffshoreFlight flight) {
    Instant now = clock.instant();
    PointOfNoReturn noReturn = monitor.pointOfNoReturn(flight, now).orElse(null);
    if (flight.status() != Status.ACTIVE) {
      return new View(null, null, null, null, null, noReturn);
    }
    ExpectedCall call = monitor.nextCall(flight).orElseThrow();
    Duration left = Duration.between(now, call.at());
    Assessment phases = alerting.assess(flight, call, now);
    if (flight.progress().onDeck()) {
      return new View(call, left, phases, TrackCheck.ON_DECK, null, noReturn);
    }
    Optional<PositionReport> seen = lastSeen(flight, now);
    TrackEstimate estimate =
        seen.filter(report -> report.groundSpeed() != null && report.trueTrack() != null)
            .flatMap(
                report ->
                    monitor.trackEstimate(
                        flight,
                        new Fix(
                            report.position(),
                            report.groundSpeed().inMetresPerSecond(),
                            report.trueTrack().inDegrees(),
                            report.timeOfApplicability())))
            .orElse(null);
    TrackCheck check =
        estimate != null
            ? TrackCheck.ESTIMATED
            : seen.isPresent() ? TrackCheck.NOT_APPROACHING : TrackCheck.NO_TRACK;
    return new View(call, left, phases, check, estimate, noReturn);
  }

  /**
   * The newest position of the one aircraft with this callsign. A simulated aircraft never answers
   * for a real flight, nor the other way round (Design Rule 6).
   */
  private Optional<PositionReport> lastSeen(OffshoreFlight flight, Instant now) {
    List<TrackState> matching =
        tracks.findAll().stream()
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
