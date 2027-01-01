package dk.helitrack.domain.airpicture;

import dk.helitrack.domain.model.GroundSpeed;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.PressureAltitude;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.model.TrueTrack;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.prediction.MeasurementNoise;
import java.time.Instant;
import java.util.Objects;

/**
 * One detection of one aircraft by one sensor: the input of {@link TrackCorrelator} (Sub-Task
 * 3.3.1).
 *
 * <p>Unlike a {@link PositionReport}, a plot may have no ICAO address: a radar that cannot
 * interrogate Mode S only knows that something is there.
 *
 * @param horizontalSigmaMetres expected position error of this plot (1 sigma), including any bias
 *     of the sensor. A radar measures an angle, so its value grows with range.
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
    double horizontalSigmaMetres,
    PressureAltitude pressureAltitude,
    GroundSpeed groundSpeed,
    TrueTrack trueTrack,
    Icao24 icao24) {

  public SensorPlot {
    Objects.requireNonNull(sensor, "sensor must not be null");
    Objects.requireNonNull(time, "time must not be null");
    Objects.requireNonNull(position, "position must not be null");
    if (!Double.isFinite(horizontalSigmaMetres) || horizontalSigmaMetres <= 0.0) {
      throw new IllegalArgumentException(
          "horizontalSigmaMetres must be finite and > 0: " + horizontalSigmaMetres);
    }
  }

  /** Converts an ADS-B style report, taking its position error from the NACp quality field. */
  public static SensorPlot from(PositionReport report) {
    return new SensorPlot(
        report.source(),
        report.timeOfApplicability(),
        report.position(),
        MeasurementNoise.fromNacp(report.quality().nacP()).horizontalSigmaMetres(),
        report.pressureAltitude(),
        report.groundSpeed(),
        report.trueTrack(),
        report.icao24());
  }

  boolean hasVelocity() {
    return groundSpeed != null && trueTrack != null;
  }
}
