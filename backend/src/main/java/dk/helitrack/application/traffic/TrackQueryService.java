package dk.helitrack.application.traffic;

import dk.helitrack.domain.airpicture.SystemTrack;
import dk.helitrack.domain.airpicture.TrackIdentity;
import dk.helitrack.domain.classification.AircraftClass;
import dk.helitrack.domain.classification.ClassificationConfidence;
import dk.helitrack.domain.model.AltitudeUnit;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.TrackFreshness;
import dk.helitrack.domain.model.TrackState;
import dk.helitrack.domain.release.ReleaseLabel;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Application use case for querying active helicopter/aircraft tracks with bounding-box, source,
 * and freshness filters (Sub-Task 1.5.1, HT-HMI-01).
 */
public final class TrackQueryService {

  private static final Comparator<TrackSnapshot> STABLE_ORDER =
      Comparator.comparing(TrackSnapshot::icao24).thenComparing(TrackSnapshot::sourceId);

  private final TrackStore trackStore;
  private final IdentityService identityService;
  private final Clock clock;

  public TrackQueryService(
      TrackStore trackStore, IdentityService identityService, Clock clock) {
    this.identityService =
        Objects.requireNonNull(identityService, "identityService must not be null");
    this.trackStore = Objects.requireNonNull(trackStore, "trackStore must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  /**
   * Evaluates {@code query} against the current track store at the clock's UTC instant, for
   * somebody with this clearance.
   */
  public QueryResult query(TrackQuery query, ReleaseLabel clearance) {
    Objects.requireNonNull(query, "query must not be null");
    Instant evaluatedAt = clock.instant();

    Map<Integer, SystemTrack> systemTracks =
        trackStore.systemTracks(clearance).stream()
            .collect(Collectors.toMap(SystemTrack::number, Function.identity()));
    List<TrackSnapshot> matched =
        trackStore.findAll(clearance).stream()
            .filter(entry -> matches(entry, query, evaluatedAt))
            .map(entry -> toSnapshot(entry, systemTracks.get(entry.systemTrackNumber()), evaluatedAt))
            .sorted(STABLE_ORDER)
            .toList();

    return new QueryResult(evaluatedAt, matched);
  }

  private static boolean matches(TrackedAircraft entry, TrackQuery query, Instant evaluatedAt) {
    TrackState state = entry.trackState();
    PositionReport latest = state.latestReport();

    if (!query.contains(latest.position())) {
      return false;
    }
    if (query.provenance() != null && state.source().provenance() != query.provenance()) {
      return false;
    }
    if (query.sourceId() != null && !state.source().sourceId().equalsIgnoreCase(query.sourceId())) {
      return false;
    }
    if (query.freshness() != null && state.freshnessAt(evaluatedAt) != query.freshness()) {
      return false;
    }
    return true;
  }

  private TrackSnapshot toSnapshot(
      TrackedAircraft entry, SystemTrack fused, Instant evaluatedAt) {
    TrackState state = entry.trackState();
    PositionReport latest = state.latestReport();
    long ageSeconds = Math.max(0L, state.dataAgeAt(evaluatedAt).toSeconds());
    TrackFreshness freshness = state.freshnessAt(evaluatedAt);

    AircraftClass aircraftClass =
        entry.classification() != null
            ? entry.classification().aircraftClass()
            : AircraftClass.UNKNOWN;
    ClassificationConfidence confidence =
        entry.classification() != null
            ? entry.classification().confidence()
            : ClassificationConfidence.NONE;

    Double pressureAltFeet =
        latest.pressureAltitude() != null
            ? latest.pressureAltitude().toUnit(AltitudeUnit.FEET).value()
            : null;
    Double geometricAltFeet =
        latest.geometricAltitude() != null
            ? latest.geometricAltitude().toUnit(AltitudeUnit.FEET).value()
            : null;
    Double groundSpeedKnots =
        latest.groundSpeed() != null ? latest.groundSpeed().inKnots() : null;
    Double trueTrackDegrees =
        latest.trueTrack() != null ? latest.trueTrack().inDegrees() : null;
    boolean emergencySquawk =
        state.lastKnownSquawk() != null && state.lastKnownSquawk().isSpecialEmergencyCode();

    return new TrackSnapshot(
        entry.systemTrackNumber(),
        state.icao24().hex(),
        state.lastKnownCallsign() != null ? state.lastKnownCallsign().value() : null,
        state.lastKnownSquawk() != null ? state.lastKnownSquawk().code() : null,
        emergencySquawk,
        aircraftClass,
        confidence,
        state.source().sourceId(),
        state.source().provenance(),
        latest.position().latitudeDegrees(),
        latest.position().longitudeDegrees(),
        pressureAltFeet,
        geometricAltFeet,
        groundSpeedKnots,
        trueTrackDegrees,
        latest.quality().onGround(),
        latest.timeOfApplicability(),
        latest.timeOfReceipt(),
        ageSeconds,
        freshness,
        fused,
        identityService.identityOf(entry.systemTrackNumber(), state.icao24()),
        entry.label());
  }

  /** Query response snapshot paired with its UTC evaluation timestamp. */
  public record QueryResult(Instant evaluatedAt, List<TrackSnapshot> tracks) {
    public QueryResult {
      Objects.requireNonNull(evaluatedAt, "evaluatedAt must not be null");
      tracks = List.copyOf(Objects.requireNonNull(tracks, "tracks must not be null"));
    }
  }

  /**
   * Read-only operator view of one active track with explicit units, source, and data age.
   *
   * @param fused the aircraft as all its sensors together see it; null if it is no longer tracked
   */
  public record TrackSnapshot(
      int systemTrackNumber,
      String icao24,
      String callsign,
      String squawk,
      boolean emergencySquawk,
      AircraftClass aircraftClass,
      ClassificationConfidence classificationConfidence,
      String sourceId,
      DataProvenance provenance,
      double latitude,
      double longitude,
      Double pressureAltitudeFeet,
      Double geometricAltitudeFeet,
      Double groundSpeedKnots,
      Double trueTrackDegrees,
      boolean onGround,
      Instant timeOfApplicability,
      Instant timeOfReceipt,
      long dataAgeSeconds,
      TrackFreshness freshness,
      SystemTrack fused,
      TrackIdentity identity,
      ReleaseLabel label) {}
}
