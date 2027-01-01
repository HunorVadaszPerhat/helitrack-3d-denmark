package dk.helitrack.domain.airpicture;

import dk.helitrack.domain.obstacle.Utm32Projection;
import java.time.Instant;
import java.util.Map;

/**
 * Best estimate of where one aircraft is, made from all its sensors (Sub-Task 3.3.2).
 *
 * @param groundSpeedMps speed over the ground in m/s
 * @param trueTrackDegrees direction of movement, clockwise from true north
 * @param turnRateDegreesPerSecond positive to the right, 0 in straight flight
 * @param uncertainty95Metres the aircraft is within this distance in about 95% of cases ({@code
 *     HT-RAP-02}). It follows the error ellipse in its longest direction, so it never flatters.
 * @param velocityUncertainty95Mps the same for the velocity, in m/s
 * @param turnRateUncertainty95 the same for the turn rate, in degrees per second
 * @param phaseProbabilities how likely each flight phase is; adds up to 1
 * @param time the moment at which all of this applies
 */
public record FusedEstimate(
    double latitudeDegrees,
    double longitudeDegrees,
    double groundSpeedMps,
    double trueTrackDegrees,
    double turnRateDegreesPerSecond,
    double uncertainty95Metres,
    double velocityUncertainty95Mps,
    double turnRateUncertainty95,
    Map<FlightPhase, Double> phaseProbabilities,
    Instant time) {

  /** In two dimensions 95% of a normal distribution lies within 2.45 sigma, not 1.96. */
  static final double SIGMAS_95 = 2.4477;

  static FusedEstimate from(FusionFilter.State state) {
    Utm32Projection.Wgs84Point point = Utm32Projection.utm32ToWgs84(state.east(), state.north());
    double gridTrack = Math.toDegrees(Math.atan2(state.eastSpeed(), state.northSpeed()));
    double trueTrack =
        gridTrack + GridNorth.convergenceDegrees(point.latitudeDegrees(), point.longitudeDegrees());
    return new FusedEstimate(
        point.latitudeDegrees(),
        point.longitudeDegrees(),
        Math.hypot(state.eastSpeed(), state.northSpeed()),
        ((trueTrack % 360) + 360) % 360,
        Math.toDegrees(state.turnRate()),
        SIGMAS_95 * state.position().largestSigma(),
        SIGMAS_95 * state.velocity().largestSigma(),
        1.96 * Math.toDegrees(state.turnRateSigma()),
        state.phases(),
        state.time());
  }

  /** The flight phase with the highest probability. */
  public FlightPhase phase() {
    return phaseProbabilities.entrySet().stream()
        .max(Map.Entry.comparingByValue())
        .orElseThrow()
        .getKey();
  }
}
