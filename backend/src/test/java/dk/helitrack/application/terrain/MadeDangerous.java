package dk.helitrack.application.terrain;

import dk.helitrack.domain.altimetry.StandardAtmosphereAltimetry;
import dk.helitrack.domain.model.AltitudeUnit;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.PressureAltitude;
import dk.helitrack.domain.model.SpeedUnit;
import dk.helitrack.domain.model.VerticalRate;
import dk.helitrack.domain.obstacle.Utm32Projection;
import dk.helitrack.domain.terrain.GroundArea;
import dk.helitrack.domain.terrain.TerrainGrid;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Real flights, changed so that they end in the ground (Sub-Task 3.4.5). Without them, the limits
 * with the fewest nuisance alerts would be the ones that never alert.
 *
 * @param reports as if the air pressure at sea level were 1013.25 hPa
 * @param impact when the aircraft hits the ground
 */
public record MadeDangerous(List<PositionReport> reports, Instant impact) {

  private static final int WINDOW_SECONDS = 120;

  /** So much of the flight has to come before the impact. */
  private static final int BEFORE_SECONDS = 60;

  /** Sinking begins after this time. */
  private static final int LEVEL_SECONDS = 20;

  private static final double CRUISE_MPS = SpeedUnit.KNOTS.toMetresPerSecond(70);

  /** Lower than this, a flight may be about to land, or flies low on purpose. */
  private static final double CRUISE_HEIGHT_METRES = 90;

  /** Without reports for so long, nothing more is going to happen. */
  private static final Duration SILENCE = Duration.ofSeconds(30);

  private record Moment(PositionReport report, double height, double ground) {}

  /** Parts of two minutes of the flight, flown lower, so that they just hit the ground. */
  public static List<MadeDangerous> lowered(
      List<PositionReport> flight, TerrainGrid terrain, double qnh) {
    List<MadeDangerous> all = new ArrayList<>();
    for (List<Moment> part : cruise(flight, terrain, qnh)) {
      double lower = Double.POSITIVE_INFINITY;
      int impact = 0;
      for (int i = 0; i < part.size(); i++) {
        double clearance = part.get(i).height - part.get(i).ground;
        if (clearance < lower) {
          lower = clearance;
          impact = i;
        }
      }
      if (secondsUntil(part, impact) < BEFORE_SECONDS) {
        continue;
      }
      List<PositionReport> reports = new ArrayList<>();
      for (Moment moment : part.subList(0, impact + 1)) {
        reports.add(
            changed(moment.report, moment.height - lower, moment.report.verticalRate()));
      }
      all.add(new MadeDangerous(reports, reports.getLast().timeOfApplicability()));
    }
    return all;
  }

  /** The same parts, but after 20 seconds the aircraft begins to sink and does not stop. */
  public static List<MadeDangerous> sinking(
      List<PositionReport> flight, TerrainGrid terrain, double qnh, double feetPerMinute) {
    List<MadeDangerous> all = new ArrayList<>();
    VerticalRate rate = VerticalRate.ofFeetPerMinute(-feetPerMinute);
    for (List<Moment> part : cruise(flight, terrain, qnh)) {
      List<PositionReport> reports = new ArrayList<>();
      double height = part.getFirst().height;
      for (int i = 0; i < part.size(); i++) {
        Moment moment = part.get(i);
        double sunk =
            Math.max(0, secondsUntil(part, i) - LEVEL_SECONDS) * -rate.metresPerSecond();
        reports.add(
            changed(
                moment.report,
                height - sunk,
                sunk > 0 ? rate : VerticalRate.ofFeetPerMinute(0)));
        if (height - sunk <= moment.ground) {
          all.add(new MadeDangerous(reports, moment.report.timeOfApplicability()));
          break;
        }
      }
    }
    return all;
  }

  /** Seconds from the first alert to the impact; 0 if there was none. */
  public double secondsOfWarning(TerrainWarningPicture picture) {
    replay(picture, reports);
    return picture.alerts.listAll().stream()
        .map(alert -> Duration.between(alert.raisedAt(), impact).toMillis() / 1e3)
        .max(Double::compare)
        .orElse(0.0);
  }

  /** Flies through the reports, with one round of warnings per second as in the running system. */
  public static void replay(TerrainWarningPicture picture, List<PositionReport> reports) {
    int next = 0;
    while (next < reports.size()) {
      picture.advance(1);
      Instant now = picture.clock.instant();
      if (reports.get(next).timeOfApplicability().isAfter(now.plus(SILENCE))) {
        picture.advance(
            Duration.between(now, reports.get(next).timeOfApplicability()).toSeconds());
        now = picture.clock.instant();
      }
      while (next < reports.size() && !reports.get(next).timeOfApplicability().isAfter(now)) {
        picture.see(reports.get(next++));
      }
      picture.evaluate();
    }
  }

  private static double secondsUntil(List<Moment> part, int index) {
    return Duration.between(
                part.getFirst().report.timeOfApplicability(),
                part.get(index).report.timeOfApplicability())
            .toMillis()
        / 1e3;
  }

  /** Parts without gaps in which the aircraft is fast and high all the time. */
  private static List<List<Moment>> cruise(
      List<PositionReport> flight, TerrainGrid terrain, double qnh) {
    List<List<Moment>> parts = new ArrayList<>();
    List<Moment> part = new ArrayList<>();
    for (PositionReport report : flight) {
      if (!part.isEmpty()) {
        double gap =
            Duration.between(
                        part.getLast().report.timeOfApplicability(), report.timeOfApplicability())
                    .toMillis()
                / 1e3;
        if (gap < 0.9) {
          continue;
        }
        if (gap > 3) {
          part = new ArrayList<>();
        }
      }
      Optional<Moment> moment = moment(report, terrain, qnh);
      if (moment.isEmpty()) {
        part = new ArrayList<>();
        continue;
      }
      part.add(moment.get());
      if (secondsUntil(part, part.size() - 1) >= WINDOW_SECONDS) {
        parts.add(part);
        part = new ArrayList<>();
      }
    }
    return parts;
  }

  private static Optional<Moment> moment(PositionReport report, TerrainGrid terrain, double qnh) {
    if (report.pressureAltitude() == null
        || report.verticalRate() == null
        || report.groundSpeed() == null
        || report.groundSpeed().inMetresPerSecond() < CRUISE_MPS) {
      return Optional.empty();
    }
    Utm32Projection.Utm32Point place =
        Utm32Projection.wgs84ToUtm32(
            report.position().latitudeDegrees(), report.position().longitudeDegrees());
    double height =
        AltitudeUnit.FEET.toMetres(
            StandardAtmosphereAltimetry.toMslFeet(report.pressureAltitude().inFeet(), qnh));
    return terrain
        .highestIn(
            GroundArea.around(
                List.of(new GroundArea.Point(place.eastingMetres(), place.northingMetres())), 10))
        .highest()
        .map(peak -> new Moment(report, height, peak.heightMetres()))
        .filter(moment -> moment.height - moment.ground >= CRUISE_HEIGHT_METRES);
  }

  private static PositionReport changed(PositionReport old, double height, VerticalRate rate) {
    return new PositionReport(
        old.icao24(),
        old.timeOfApplicability(),
        old.timeOfReceipt(),
        old.source(),
        old.position(),
        PressureAltitude.of(height / 0.3048, AltitudeUnit.FEET),
        null,
        old.callsign(),
        null,
        old.groundSpeed(),
        old.trueTrack(),
        rate,
        old.quality());
  }
}
