package dk.helitrack.application.tactical;

import dk.helitrack.application.traffic.TrackQueryService.TrackSnapshot;
import dk.helitrack.domain.airpicture.FusedEstimate;
import dk.helitrack.domain.airpicture.Identity;
import dk.helitrack.domain.classification.AircraftClass;
import dk.helitrack.domain.model.DataProvenance;

/**
 * A track that may leave HeliTrack (Sub-Task 3.3.5, {@code HT-RAP-03}).
 *
 * <p>Only {@link ReleasePolicy} can create one, and everything that sends tracks accepts nothing
 * else. Sending a track that no rule released therefore does not compile.
 *
 * <p>It holds only what the receiver needs. Which sensors see the aircraft, who set its identity
 * and why stay here.
 */
public final class ReleasedTrack {

  private final TrackSnapshot track;

  ReleasedTrack(TrackSnapshot track) {
    this.track = track;
  }

  public int systemTrackNumber() {
    return track.systemTrackNumber();
  }

  public String icao24() {
    return track.icao24();
  }

  /** May be null. */
  public String callsign() {
    return track.callsign();
  }

  public DataProvenance provenance() {
    return track.provenance();
  }

  public Identity identity() {
    return track.identity().identity();
  }

  public AircraftClass aircraftClass() {
    return track.aircraftClass();
  }

  public FusedEstimate estimate() {
    return track.fused().estimate();
  }

  /** Height above the WGS-84 ellipsoid, or null. */
  public Double geometricAltitudeFeet() {
    return track.geometricAltitudeFeet();
  }
}
