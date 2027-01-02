package dk.helitrack.adapter.in.web;

import dk.helitrack.application.traffic.TrackQueryService;
import dk.helitrack.domain.release.ReleaseLabel;
import java.time.Instant;

/**
 * Operator-facing JSON representation of one tracked aircraft returned by {@code GET
 * /api/v1/tracks} (Sub-Task 1.5.1, HT-HMI-01).
 *
 * <p>Units are explicit in field names (feet, knots, degrees true, seconds) and all timestamps are
 * UTC ISO-8601 instants.
 *
 * @param label who may see it (Sub-Task 3.6.3)
 */
public record TrackView(
    int systemTrackNumber,
    String icao24,
    String callsign,
    String squawk,
    boolean emergencySquawk,
    String aircraftClass,
    String classificationConfidence,
    String sourceId,
    String provenance,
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
    String freshness,
    FusedPositionView fused,
    TrackIdentityView identity,
    ReleaseLabel label) {

  public static TrackView from(TrackQueryService.TrackSnapshot s) {
    return new TrackView(
        s.systemTrackNumber(),
        s.icao24(),
        s.callsign(),
        s.squawk(),
        s.emergencySquawk(),
        s.aircraftClass().name(),
        s.classificationConfidence().name(),
        s.sourceId(),
        s.provenance().name(),
        s.latitude(),
        s.longitude(),
        s.pressureAltitudeFeet(),
        s.geometricAltitudeFeet(),
        s.groundSpeedKnots(),
        s.trueTrackDegrees(),
        s.onGround(),
        s.timeOfApplicability(),
        s.timeOfReceipt(),
        s.dataAgeSeconds(),
        s.freshness().name(),
        s.fused() == null ? null : FusedPositionView.from(s.fused()),
        TrackIdentityView.from(s.identity()),
        s.label());
  }
}
