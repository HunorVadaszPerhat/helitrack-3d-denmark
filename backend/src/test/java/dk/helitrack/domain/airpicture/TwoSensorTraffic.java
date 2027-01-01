package dk.helitrack.domain.airpicture;

import dk.helitrack.domain.model.AltitudeUnit;
import dk.helitrack.domain.model.GroundSpeed;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.PressureAltitude;
import dk.helitrack.domain.model.SpeedUnit;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.model.TrueTrack;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.obstacle.Utm32Projection;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Invented traffic with a known truth, seen by an ADS-B network and by a radar without Mode S
 * (Sub-Task 3.3.1). The truth never reaches the correlator; only the test compares against it.
 *
 * <p>Aircraft come in neighbouring pairs, because a lone helicopter is easy. By index modulo 8: 0
 * and 1 cross each other's path at the same height, 2 and 3 fly side by side 0.5 NM apart, 4 and 5
 * circle near each other, 6 cruises and 7 hovers.
 */
final class TwoSensorTraffic {

  static final SurveillanceSource ADSB = SurveillanceSource.simulated("adsb-network");
  static final SurveillanceSource RADAR = SurveillanceSource.simulated("radar-billund");
  static final double RADAR_TURN_SECONDS = 4.0;

  private static final double RADAR_EAST = 509_000.0; // Near Billund, EKBI
  private static final double RADAR_NORTH = 6_177_000.0;
  private static final double RADAR_RANGE_SIGMA_METRES = 50.0;
  private static final double RADAR_AZIMUTH_SIGMA = Math.toRadians(0.08);
  private static final double RADAR_RANGE_BIAS_METRES = 40.0;
  private static final double RADAR_AZIMUTH_BIAS = Math.toRadians(0.05);

  /** What the operator knows about the two sensors: their noise, but not the bias of the radar. */
  static SensorProfile profileOf(SurveillanceSource sensor) {
    Utm32Projection.Wgs84Point site = Utm32Projection.utm32ToWgs84(RADAR_EAST, RADAR_NORTH);
    return sensor.equals(RADAR)
        ? SensorProfile.radar(
            Wgs84Position.of(site.latitudeDegrees(), site.longitudeDegrees()),
            RADAR_RANGE_SIGMA_METRES,
            Math.toDegrees(RADAR_AZIMUTH_SIGMA))
        : SensorProfile.adsb();
  }

  /** A plot together with the index of the aircraft that really caused it. */
  record TruePlot(int aircraft, SensorPlot plot) {}

  private static final class Aircraft {
    double east;
    double north;
    double speed;
    double heading;
    double turnRate;
    double altitudeFeet;
    double adsbSilentFrom = Double.MAX_VALUE;
    double adsbSilentUntil = Double.MAX_VALUE;
  }

  private final List<Aircraft> fleet = new ArrayList<>();
  private final Random random;
  private final Instant start;

  TwoSensorTraffic(int count, long seed, Instant start) {
    this.random = new Random(seed);
    this.start = start;
    for (int i = 0; i < count; i++) {
      fleet.add(create(i));
    }
  }

  private Aircraft create(int index) {
    Aircraft a = new Aircraft();
    Aircraft partner = index % 2 == 1 ? fleet.get(index - 1) : null;
    if (partner == null) {
      double bearing = random.nextDouble() * 2 * Math.PI;
      double range = 15_000 + random.nextDouble() * 110_000;
      a.east = RADAR_EAST + range * Math.sin(bearing);
      a.north = RADAR_NORTH + range * Math.cos(bearing);
      a.speed = 50 + random.nextDouble() * 25; // 97 to 146 kt
      a.heading = random.nextDouble() * 2 * Math.PI;
      a.altitudeFeet = 1_000 + random.nextInt(5) * 500;
    }
    switch (index % 8) {
      case 1 -> { // Meets its partner after 2 to 5 minutes, at the same height
        double meetAt = 120 + random.nextDouble() * 180;
        double angle = Math.toRadians(40 + random.nextDouble() * 280);
        a.speed = 50 + random.nextDouble() * 25;
        a.heading = partner.heading + angle;
        a.east =
            partner.east
                + meetAt
                    * (partner.speed * Math.sin(partner.heading) - a.speed * Math.sin(a.heading));
        a.north =
            partner.north
                + meetAt
                    * (partner.speed * Math.cos(partner.heading) - a.speed * Math.cos(a.heading));
        a.altitudeFeet = partner.altitudeFeet;
      }
      case 3 -> beside(a, partner, 926);
      case 4 -> a.turnRate = Math.toRadians(3);
      case 5 -> {
        beside(a, partner, 2_500);
        a.turnRate = Math.toRadians(-3);
      }
      case 7 -> {
        beside(a, partner, 4_000);
        a.speed = 0;
      }
      default -> {}
    }
    if (index % 5 == 0) { // ADS-B fails for a while; the radar carries the track alone
      a.adsbSilentFrom = 100 + random.nextDouble() * 200;
      a.adsbSilentUntil = a.adsbSilentFrom + 30 + random.nextDouble() * 90;
    }
    return a;
  }

  private static void beside(Aircraft a, Aircraft partner, double metres) {
    a.east = partner.east + metres * Math.cos(partner.heading);
    a.north = partner.north - metres * Math.sin(partner.heading);
    a.speed = partner.speed;
    a.heading = partner.heading;
    a.altitudeFeet = partner.altitudeFeet;
  }

  void advance(double seconds) {
    for (Aircraft a : fleet) {
      double middle = a.heading + a.turnRate * seconds / 2;
      a.east += a.speed * Math.sin(middle) * seconds;
      a.north += a.speed * Math.cos(middle) * seconds;
      a.heading += a.turnRate * seconds;
    }
  }

  /** ADS-B positions: precise, every second, with an address; one report in ten gets lost. */
  List<TruePlot> adsbPlots(double time) {
    List<TruePlot> plots = new ArrayList<>();
    for (int i = 0; i < fleet.size(); i++) {
      Aircraft a = fleet.get(i);
      boolean silent = time >= a.adsbSilentFrom && time < a.adsbSilentUntil;
      if (silent || random.nextDouble() < 0.1) {
        continue;
      }
      double sigma = 15.0; // NACp 9
      plots.add(
          plot(
              i,
              ADSB,
              time,
              a.east + random.nextGaussian() * sigma,
              a.north + random.nextGaussian() * sigma,
              sigma,
              25,
              1.0,
              Icao24.of(String.format("45%04X", i))));
    }
    return plots;
  }

  /**
   * One radar turn: no addresses, one aircraft in twenty missed, errors that grow with range, and a
   * constant bias in range and azimuth.
   */
  List<TruePlot> radarPlots(double time) {
    List<TruePlot> plots = new ArrayList<>();
    for (int i = 0; i < fleet.size(); i++) {
      if (random.nextDouble() < 0.05) {
        continue;
      }
      Aircraft a = fleet.get(i);
      double range = Math.hypot(a.east - RADAR_EAST, a.north - RADAR_NORTH);
      double azimuth = Math.atan2(a.east - RADAR_EAST, a.north - RADAR_NORTH);
      double measuredRange =
          range + RADAR_RANGE_BIAS_METRES + random.nextGaussian() * RADAR_RANGE_SIGMA_METRES;
      double measuredAzimuth =
          azimuth + RADAR_AZIMUTH_BIAS + random.nextGaussian() * RADAR_AZIMUTH_SIGMA;
      plots.add(
          plot(
              i,
              RADAR,
              time,
              RADAR_EAST + measuredRange * Math.sin(measuredAzimuth),
              RADAR_NORTH + measuredRange * Math.cos(measuredAzimuth),
              null,
              100,
              3.0,
              null));
    }
    return plots;
  }

  private TruePlot plot(
      int index,
      SurveillanceSource sensor,
      double time,
      double east,
      double north,
      Double statedSigma,
      int altitudeStepFeet,
      double speedSigma,
      Icao24 address) {
    Aircraft a = fleet.get(index);
    double vEast = a.speed * Math.sin(a.heading) + random.nextGaussian() * speedSigma;
    double vNorth = a.speed * Math.cos(a.heading) + random.nextGaussian() * speedSigma;
    Utm32Projection.Wgs84Point point = Utm32Projection.utm32ToWgs84(east, north);
    return new TruePlot(
        index,
        new SensorPlot(
            sensor,
            start.plusNanos(Math.round(time * 1e9)),
            Wgs84Position.of(point.latitudeDegrees(), point.longitudeDegrees()),
            statedSigma,
            PressureAltitude.of(
                Math.round(a.altitudeFeet / altitudeStepFeet) * (double) altitudeStepFeet,
                AltitudeUnit.FEET),
            GroundSpeed.of(Math.hypot(vEast, vNorth), SpeedUnit.METRES_PER_SECOND),
            TrueTrack.ofDegrees(
                (Math.toDegrees(Math.atan2(vEast, vNorth))
                        + GridNorth.convergenceDegrees(
                            point.latitudeDegrees(), point.longitudeDegrees())
                        + 360.0)
                    % 360.0),
            address));
  }
}
