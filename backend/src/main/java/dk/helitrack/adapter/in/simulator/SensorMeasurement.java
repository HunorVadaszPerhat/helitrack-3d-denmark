package dk.helitrack.adapter.in.simulator;

import dk.helitrack.domain.model.Wgs84Position;
import java.time.Instant;
import java.util.Objects;

/**
 * What a simulated receiver reports about one aircraft: the true state degraded by noise, in the
 * units OpenSky uses on the wire (metres, metres per second, degrees) (Sub-Task 1.4.3).
 *
 * @param measuredAt instant the state applies to (becomes the report's time of applicability)
 * @param position noisy WGS-84 position
 * @param baroAltitudeMetres noisy pressure altitude relative to 1013.25 hPa
 * @param geometricAltitudeMetres noisy height above the WGS-84 ellipsoid
 * @param groundSpeedMetresPerSecond noisy ground speed, never negative
 * @param trueTrackDegrees noisy true track in [0, 360), or {@code null} when stationary
 * @param verticalRateMetresPerSecond true vertical rate (climb positive)
 * @param onGround whether the aircraft is on the ground
 * @param receiverId receiver that heard the aircraft
 * @param rangeNauticalMiles ground distance from that receiver
 */
public record SensorMeasurement(
    Instant measuredAt,
    Wgs84Position position,
    double baroAltitudeMetres,
    double geometricAltitudeMetres,
    double groundSpeedMetresPerSecond,
    Double trueTrackDegrees,
    double verticalRateMetresPerSecond,
    boolean onGround,
    String receiverId,
    double rangeNauticalMiles) {

  public SensorMeasurement {
    Objects.requireNonNull(measuredAt, "measuredAt must not be null");
    Objects.requireNonNull(position, "position must not be null");
    Objects.requireNonNull(receiverId, "receiverId must not be null");
  }
}
