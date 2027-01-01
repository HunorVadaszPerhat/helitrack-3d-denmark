package dk.helitrack.domain.airpicture;

import dk.helitrack.domain.model.GroundSpeed;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.PressureAltitude;
import dk.helitrack.domain.model.ReportQuality;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.model.TrueTrack;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.surveillance.SurveillanceQuality;
import java.time.Instant;
import java.util.Objects;

/**
 * One detection of one aircraft by one sensor: the input of {@link TrackCorrelator} (Sub-Task
 * 3.3.1).
 *
 * <p>Unlike a {@link PositionReport}, a plot may have no ICAO address: a radar that cannot
 * interrogate Mode S only knows that something is there.
 *
 * @param statedSigmaMetres position error that the report itself states (1 sigma), or null if it
 *     states none; then {@link SensorProfile} says what to expect of the sensor
 * @param pressureAltitude may be null. Only pressure altitude is compared between sensors, because
 *     mixing it with geometric height would invent differences of hundreds of feet.
 * @param groundSpeed may be null
 * @param trueTrack may be null
 * @param icao24 may be null
 */
public record SensorPlot(
    SurveillanceSource sensor,
    Instant time,
    Wgs84Position position,
    Double statedSigmaMetres,
    PressureAltitude pressureAltitude,
    GroundSpeed groundSpeed,
    TrueTrack trueTrack,
    Icao24 icao24) {

  public SensorPlot {
    Objects.requireNonNull(sensor, "sensor must not be null");
    Objects.requireNonNull(time, "time must not be null");
    Objects.requireNonNull(position, "position must not be null");
    if (statedSigmaMetres != null && !(statedSigmaMetres > 0 && statedSigmaMetres < 1e6)) {
      throw new IllegalArgumentException("statedSigmaMetres out of range: " + statedSigmaMetres);
    }
  }

  /** Converts an ADS-B style report, taking its position error from the NACp quality field. */
  public static SensorPlot from(PositionReport report) {
    return new SensorPlot(
        report.source(),
        report.timeOfApplicability(),
        report.position(),
        sigmaFrom(report.quality()),
        report.pressureAltitude(),
        report.groundSpeed(),
        report.trueTrack(),
        report.icao24());
  }

  /**
   * NACp promises a radius that holds 95% of positions. NACp 0 means "unknown", which is a warning
   * and not a missing value, so it counts as the worst category.
   */
  private static Double sigmaFrom(ReportQuality quality) {
    if (quality.nacP() == null) {
      return null;
    }
    int nacp = Math.max(1, quality.nacP());
    return SurveillanceQuality.of(null, nacp, null).epu95Metres() / FusedEstimate.SIGMAS_95;
  }

  /** Below walking pace there is no meaningful direction, but "not moving" is still a velocity. */
  boolean hasVelocity() {
    return groundSpeed != null && (trueTrack != null || groundSpeed.inMetresPerSecond() < 1.5);
  }

  double trackDegreesOrZero() {
    return trueTrack == null ? 0 : trueTrack.inDegrees();
  }
}
