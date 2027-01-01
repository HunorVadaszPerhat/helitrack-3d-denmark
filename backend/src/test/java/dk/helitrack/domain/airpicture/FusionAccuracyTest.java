package dk.helitrack.domain.airpicture;

import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.domain.model.GroundSpeed;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.SpeedUnit;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.model.TrueTrack;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.obstacle.Utm32Projection;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.function.Function;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * "Done when" check of Sub-Task 3.3.2: the fused error is no worse than the best single sensor in
 * each flight phase ({@code HT-RAP-02}).
 *
 * <p>Helicopters fly cruise, turn, cruise, slow down, hover, speed up, with a known truth. The same
 * plots go to three correlators: one gets ADS-B only, one the radar only, one both. Every correlator
 * is the production code, so a single sensor is <em>also</em> filtered: the fused result has to beat
 * a good opponent, not raw plots. All three are asked every second for the position at that second.
 */
@Execution(ExecutionMode.CONCURRENT)
class FusionAccuracyTest {

  private static final Logger log = LoggerFactory.getLogger(FusionAccuracyTest.class);

  private static final Instant START = Instant.parse("2027-01-01T10:00:00Z");
  private static final SurveillanceSource ADSB = SurveillanceSource.simulated("adsb");
  private static final SurveillanceSource RADAR = SurveillanceSource.simulated("radar");

  private static final double RADAR_EAST = 509_000.0; // Near Billund, EKBI
  private static final double RADAR_NORTH = 6_177_000.0;

  private static final int SEEDS = 20;
  private static final int AIRCRAFT = 12;
  private static final int SECONDS = 600;
  private static final int WARM_UP_SECONDS = 60;

  /**
   * @param adsbSigma real ADS-B noise, metres, stated correctly by the aircraft
   * @param adsbInterval seconds between ADS-B reports
   * @param rangeSigma radar noise in range, metres
   * @param azimuthSigma radar noise in azimuth, degrees
   * @param rangeBias constant radar error in range, metres; unknown to the filter
   * @param azimuthBias constant radar error in azimuth, degrees; unknown to the filter
   * @param maxRange how far from the radar the traffic is, metres
   */
  enum Setting {
    GOOD_ADSB(12, 1, 50, 0.08, 60, 0.1, 110_000),
    EQUAL_SENSORS(60, 4, 40, 0.05, 60, 0.1, 50_000),
    POOR_ADSB_NEAR_RADAR(150, 5, 30, 0.05, 60, 0.1, 30_000),
    /** The hardest opponent: a near, perfectly aligned radar against an almost useless ADS-B. */
    POOR_ADSB_PERFECT_RADAR(150, 5, 30, 0.05, 0, 0, 30_000);

    final double adsbSigma;
    final int adsbInterval;
    final double rangeSigma;
    final double azimuthSigma;
    final double rangeBias;
    final double azimuthBias;
    final double maxRange;

    Setting(
        double adsbSigma,
        int adsbInterval,
        double rangeSigma,
        double azimuthSigma,
        double rangeBias,
        double azimuthBias,
        double maxRange) {
      this.adsbSigma = adsbSigma;
      this.adsbInterval = adsbInterval;
      this.rangeSigma = rangeSigma;
      this.azimuthSigma = azimuthSigma;
      this.rangeBias = rangeBias;
      this.azimuthBias = azimuthBias;
      this.maxRange = maxRange;
    }
  }

  @ParameterizedTest
  @EnumSource(Setting.class)
  @DisplayName("3.3.2: fused error is no worse than the best single sensor in each flight phase")
  void fusedIsNoWorseThanTheBestSensor(Setting setting) {
    Map<FlightPhase, Errors> adsb = emptyErrors();
    Map<FlightPhase, Errors> radar = emptyErrors();
    Map<FlightPhase, Errors> fused = emptyErrors();
    for (int seed = 1; seed <= SEEDS; seed++) {
      fly(setting, seed, adsb, radar, fused);
    }

    for (FlightPhase phase : FlightPhase.values()) {
      Errors a = adsb.get(phase);
      Errors r = radar.get(phase);
      Errors f = fused.get(phase);
      log.info(
          "3.3.2 {} {}: RMS error ADS-B {} m, radar {} m, fused {} m; inside 95% radius:"
              + " ADS-B {}%, radar {}%, fused {}%",
          setting,
          phase,
          twoDecimals(a.rms()),
          twoDecimals(r.rms()),
          twoDecimals(f.rms()),
          Math.round(100 * a.coverage()),
          Math.round(100 * r.coverage()),
          Math.round(100 * f.coverage()));
    }
    for (FlightPhase phase : FlightPhase.values()) {
      double best = Math.min(adsb.get(phase).rms(), radar.get(phase).rms());
      assertThat(fused.get(phase).rms()).as("%s RMS error", phase).isLessThanOrEqualTo(best);
      assertThat(fused.get(phase).coverage()).as("%s 95%% radius holds", phase).isGreaterThan(0.9);
    }
  }

  private static String twoDecimals(double value) {
    return String.format(Locale.ROOT, "%.2f", value);
  }

  private static void fly(
      Setting setting,
      int seed,
      Map<FlightPhase, Errors> adsbErrors,
      Map<FlightPhase, Errors> radarErrors,
      Map<FlightPhase, Errors> fusedErrors) {
    Random random = new Random(seed);
    MutableClock clock = new MutableClock(START);
    Function<SurveillanceSource, SensorProfile> profiles = profiles(setting);
    TrackCorrelator adsbOnly = new TrackCorrelator(clock, profiles);
    TrackCorrelator radarOnly = new TrackCorrelator(clock, profiles);
    TrackCorrelator both = new TrackCorrelator(clock, profiles);
    List<Helicopter> fleet = new ArrayList<>();
    for (int i = 0; i < AIRCRAFT; i++) {
      fleet.add(new Helicopter(random, setting.maxRange, i * 2 * Math.PI / AIRCRAFT));
    }

    for (int second = 0; second < SECONDS; second++) {
      Instant now = START.plusSeconds(second);
      clock.set(now);
      List<SensorPlot> adsbPlots = new ArrayList<>();
      List<SensorPlot> radarPlots = new ArrayList<>();
      for (int i = 0; i < AIRCRAFT; i++) {
        Helicopter h = fleet.get(i);
        h.advance(second);
        Icao24 address = Icao24.of(String.format("4580%02X", i));
        if (second % setting.adsbInterval == 0 && random.nextDouble() > 0.1) {
          adsbPlots.add(adsbPlot(setting, h, now, address, random));
        }
        if (second % 4 == 0 && random.nextDouble() > 0.05) {
          radarPlots.add(radarPlot(setting, h, now, address, random));
        }
      }
      adsbOnly.correlate(adsbPlots);
      radarOnly.correlate(radarPlots);
      both.correlate(adsbPlots);
      both.correlate(radarPlots);

      if (second >= WARM_UP_SECONDS) {
        measure(adsbOnly, fleet, now, adsbErrors);
        measure(radarOnly, fleet, now, radarErrors);
        measure(both, fleet, now, fusedErrors);
      }
    }
  }

  private static void measure(
      TrackCorrelator correlator,
      List<Helicopter> fleet,
      Instant now,
      Map<FlightPhase, Errors> errors) {
    List<SystemTrack> tracks =
        correlator.tracksAt(now).stream()
            .sorted(Comparator.comparing(track -> track.icao24().orElseThrow().toString()))
            .toList();
    assertThat(tracks).hasSameSizeAs(fleet);
    for (int i = 0; i < fleet.size(); i++) {
      Helicopter h = fleet.get(i);
      FusedEstimate estimate = tracks.get(i).estimate();
      Utm32Projection.Utm32Point point =
          Utm32Projection.wgs84ToUtm32(estimate.latitudeDegrees(), estimate.longitudeDegrees());
      errors
          .get(h.phase)
          .add(
              Math.hypot(point.eastingMetres() - h.east, point.northingMetres() - h.north),
              estimate.uncertainty95Metres());
    }
  }

  private static Function<SurveillanceSource, SensorProfile> profiles(Setting setting) {
    SensorProfile radar =
        SensorProfile.radar(
            position(RADAR_EAST, RADAR_NORTH), setting.rangeSigma, setting.azimuthSigma);
    return sensor -> sensor.equals(RADAR) ? radar : SensorProfile.adsb();
  }

  private static SensorPlot adsbPlot(
      Setting setting, Helicopter h, Instant time, Icao24 address, Random random) {
    return plot(
        ADSB,
        time,
        h.east + random.nextGaussian() * setting.adsbSigma,
        h.north + random.nextGaussian() * setting.adsbSigma,
        setting.adsbSigma,
        h,
        1.0,
        address,
        random);
  }

  private static SensorPlot radarPlot(
      Setting setting, Helicopter h, Instant time, Icao24 address, Random random) {
    double range =
        Math.hypot(h.east - RADAR_EAST, h.north - RADAR_NORTH)
            + setting.rangeBias
            + random.nextGaussian() * setting.rangeSigma;
    double azimuth =
        Math.atan2(h.east - RADAR_EAST, h.north - RADAR_NORTH)
            + Math.toRadians(setting.azimuthBias)
            + random.nextGaussian() * Math.toRadians(setting.azimuthSigma);
    return plot(
        RADAR,
        time,
        RADAR_EAST + range * Math.sin(azimuth),
        RADAR_NORTH + range * Math.cos(azimuth),
        null,
        h,
        3.0,
        address,
        random);
  }

  private static SensorPlot plot(
      SurveillanceSource sensor,
      Instant time,
      double east,
      double north,
      Double statedSigma,
      Helicopter h,
      double speedSigma,
      Icao24 address,
      Random random) {
    Wgs84Position position = position(east, north);
    double eastSpeed = h.speed * Math.sin(h.heading) + random.nextGaussian() * speedSigma;
    double northSpeed = h.speed * Math.cos(h.heading) + random.nextGaussian() * speedSigma;
    double track =
        Math.toDegrees(Math.atan2(eastSpeed, northSpeed))
            + GridNorth.convergenceDegrees(position.latitudeDegrees(), position.longitudeDegrees());
    return new SensorPlot(
        sensor,
        time,
        position,
        statedSigma,
        null,
        GroundSpeed.of(Math.hypot(eastSpeed, northSpeed), SpeedUnit.METRES_PER_SECOND),
        TrueTrack.ofDegrees(((track % 360) + 360) % 360),
        address);
  }

  private static Wgs84Position position(double east, double north) {
    Utm32Projection.Wgs84Point point = Utm32Projection.utm32ToWgs84(east, north);
    return Wgs84Position.of(point.latitudeDegrees(), point.longitudeDegrees());
  }

  private static Map<FlightPhase, Errors> emptyErrors() {
    Map<FlightPhase, Errors> errors = new EnumMap<>(FlightPhase.class);
    for (FlightPhase phase : FlightPhase.values()) {
      errors.put(phase, new Errors());
    }
    return errors;
  }

  private static final class Errors {
    private double sumOfSquares;
    private int inside;
    private int count;

    void add(double metres, double radius) {
      sumOfSquares += metres * metres;
      inside += metres <= radius ? 1 : 0;
      count++;
    }

    double rms() {
      return Math.sqrt(sumOfSquares / count);
    }

    double coverage() {
      return (double) inside / count;
    }
  }

  /** Repeats a flight of 180 s: cruise, rate-one turn, cruise, slow down, hover, speed up. */
  private static final class Helicopter {
    private static final double CRUISE_SPEED = 65.0;
    private static final double BRAKING = 65.0 / 30.0;

    private final int offset;
    private final double turnDirection;
    private double heading;
    private double speed = CRUISE_SPEED;
    private double east;
    private double north;
    private FlightPhase phase = FlightPhase.CRUISE;

    Helicopter(Random random, double maxRange, double bearing) {
      double range = maxRange * (0.5 + 0.5 * random.nextDouble());
      east = RADAR_EAST + range * Math.sin(bearing);
      north = RADAR_NORTH + range * Math.cos(bearing);
      heading = random.nextDouble() * 2 * Math.PI;
      offset = random.nextInt(50);
      turnDirection = random.nextBoolean() ? 1 : -1;
    }

    /** Moves on by one second, in small steps. */
    void advance(int second) {
      int t = (second + offset) % 180;
      double turnRate = 0;
      double acceleration = 0;
      if (t < 50) {
        phase = FlightPhase.CRUISE;
      } else if (t < 80) {
        phase = FlightPhase.TURN;
        turnRate = turnDirection * Math.toRadians(3);
      } else if (t < 90) {
        phase = FlightPhase.CRUISE;
      } else if (t < 120) {
        phase = FlightPhase.TURN; // Changing speed
        acceleration = -BRAKING;
      } else if (t < 150) {
        phase = FlightPhase.HOVER;
      } else {
        phase = FlightPhase.TURN;
        acceleration = BRAKING;
      }
      for (int i = 0; i < 20; i++) {
        heading += turnRate / 20;
        speed = Math.clamp(speed + acceleration / 20, 0, CRUISE_SPEED);
        east += speed * Math.sin(heading) / 20;
        north += speed * Math.cos(heading) / 20;
      }
    }
  }
}
