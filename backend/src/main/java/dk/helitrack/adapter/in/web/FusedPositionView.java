package dk.helitrack.adapter.in.web;

import dk.helitrack.domain.airpicture.SystemTrack;
import java.time.Instant;
import java.util.List;

/**
 * Position of one aircraft, combined from all its sensors, with its quality (Sub-Task 3.3.2; {@code
 * HT-RAP-02}, {@code HT-SUR-03}).
 */
public record FusedPositionView(
    double latitude,
    double longitude,
    double uncertainty95Metres,
    boolean accuracyAssumed,
    List<String> sensors,
    Instant timeOfApplicability) {

  static FusedPositionView from(SystemTrack track) {
    return new FusedPositionView(
        track.estimate().latitudeDegrees(),
        track.estimate().longitudeDegrees(),
        track.estimate().uncertainty95Metres(),
        track.accuracyAssumed(),
        track.sensors().stream().map(sensor -> sensor.sourceId()).sorted().toList(),
        track.estimate().time());
  }
}
