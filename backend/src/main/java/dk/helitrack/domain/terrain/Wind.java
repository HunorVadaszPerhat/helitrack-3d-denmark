package dk.helitrack.domain.terrain;

import dk.helitrack.domain.airpicture.FusedEstimate;

/**
 * Wind around an aircraft.
 *
 * @param fromDegrees where it comes from, from true north
 */
public record Wind(double fromDegrees, double speedMps) {

  /**
   * Airspeed of the aircraft. We only see how fast it moves over the ground. An error of the wind
   * is an error of the airspeed.
   */
  double airspeedMps(FusedEstimate estimate) {
    double track = Math.toRadians(estimate.trueTrackDegrees());
    double from = Math.toRadians(fromDegrees);
    return Math.hypot(
        estimate.groundSpeedMps() * Math.sin(track) + speedMps * Math.sin(from),
        estimate.groundSpeedMps() * Math.cos(track) + speedMps * Math.cos(from));
  }
}
