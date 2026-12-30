package dk.helitrack.adapter.in.simulator;

import dk.helitrack.domain.model.AltitudeUnit;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.Wgs84Position;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.random.RandomGenerator;

/**
 * Turns perfect simulated truth into what a ground receiver would really report (Sub-Task 1.4.3).
 *
 * <p>Order of effects for each aircraft and poll: <strong>coverage</strong> (is any receiver in
 * line of sight and within range?), <strong>dropout</strong> (does this report get lost, possibly
 * in a burst?), then <strong>noise</strong> on position, altitude, speed and track. Reporting delay
 * is drawn separately through {@link #drawLatency()} because it decides which instant of the truth
 * is looked at.
 *
 * <p>All randomness comes from the injected {@link RandomGenerator}, so a fixed seed reproduces the
 * same sensor behaviour (the full repeatability contract is delivered by Sub-Task 1.4.4). Instances
 * are not thread-safe; {@link SimulatedOpenSkyStateClient} serialises access.
 */
public final class SensorModel {

  /** Noise samples are clipped to this many standard deviations so errors stay bounded. */
  public static final double NOISE_CLIP_SIGMAS = 4.0;

  private static final double FEET_TO_METRES = 0.3048;
  private static final double KNOTS_TO_METRES_PER_SECOND = 1852.0 / 3600.0;
  private static final double FPM_TO_METRES_PER_SECOND = FEET_TO_METRES / 60.0;

  private final SensorModelProperties properties;
  private final RandomGenerator random;
  private final Map<Icao24, Instant> silentUntil = new HashMap<>();

  public SensorModel(SensorModelProperties properties, RandomGenerator random) {
    this.properties = Objects.requireNonNull(properties, "properties must not be null");
    this.random = Objects.requireNonNull(random, "random must not be null");
  }

  public SensorModelProperties properties() {
    return properties;
  }

  /** Age of the next report when it reaches us: base delay plus uniform jitter. */
  public Duration drawLatency() {
    long jitterNanos = properties.delayJitter().toNanos();
    long extra = jitterNanos > 0 ? (long) (random.nextDouble() * jitterNanos) : 0L;
    return properties.baseDelay().plusNanos(extra);
  }

  /** Returns the receiver with the shortest range that can hear the aircraft, if any. */
  public Optional<ReceiverSite> bestReceiver(Wgs84Position position, double altitudeFeetMsl) {
    ReceiverSite best = null;
    double bestRangeNm = Double.MAX_VALUE;
    for (ReceiverSite receiver : properties.receivers()) {
      double rangeNm = Wgs84Geodesy.distanceNauticalMiles(receiver.position(), position);
      double limitNm =
          Math.min(
              properties.maxRangeNm(),
              RadioHorizon.lineOfSightNauticalMiles(
                  receiver.antennaHeightFeet(), altitudeFeetMsl));
      if (rangeNm <= limitNm && rangeNm < bestRangeNm) {
        best = receiver;
        bestRangeNm = rangeNm;
      }
    }
    return Optional.ofNullable(best);
  }

  /** True when at least one receiver can hear an aircraft at this place and height. */
  public boolean isCovered(Wgs84Position position, double altitudeFeetMsl) {
    return bestReceiver(position, altitudeFeetMsl).isPresent();
  }

  /**
   * Observes one aircraft. Returns empty when it is out of coverage or its report was dropped.
   *
   * @param aircraft aircraft address, used to track burst dropouts per aircraft
   * @param truth true simulated state at the instant being observed
   * @param now instant the poll is made, used only for burst dropout timing
   */
  public Optional<SensorMeasurement> sense(
      Icao24 aircraft, HelicopterKinematicState truth, Instant now) {
    Objects.requireNonNull(aircraft, "aircraft must not be null");
    Objects.requireNonNull(truth, "truth must not be null");
    Objects.requireNonNull(now, "now must not be null");

    double truthAltitudeFeet = truth.altitudeMsl().toUnit(AltitudeUnit.FEET).value();
    Optional<ReceiverSite> receiver = bestReceiver(truth.position(), truthAltitudeFeet);
    if (receiver.isEmpty()) {
      return Optional.empty();
    }

    Instant silentEnd = silentUntil.get(aircraft);
    if (silentEnd != null) {
      if (now.isBefore(silentEnd)) {
        return Optional.empty();
      }
      silentUntil.remove(aircraft);
    }
    if (properties.dropoutProbability() > 0.0 && random.nextDouble() < properties.dropoutProbability()) {
      if (!properties.burstDuration().isZero()) {
        silentUntil.put(aircraft, now.plus(properties.burstDuration()));
      }
      return Optional.empty();
    }

    double northMetres = noise(properties.positionNoiseMetres());
    double eastMetres = noise(properties.positionNoiseMetres());
    Wgs84Position noisyPosition = Wgs84Geodesy.displace(truth.position(), northMetres, eastMetres);

    double pressureOffsetFeet =
        (SensorModelProperties.STANDARD_PRESSURE_HPA - properties.qnhHpa())
            * SensorModelProperties.FEET_PER_HPA;
    double baroFeet = truthAltitudeFeet + pressureOffsetFeet + noise(properties.altitudeNoiseFeet());
    double geoFeet = truthAltitudeFeet + noise(properties.altitudeNoiseFeet());
    double baroMetres = baroFeet * FEET_TO_METRES;
    double geoMetres = geoFeet * FEET_TO_METRES + properties.geoidSeparationMetres();

    double speedKnots = Math.max(0.0, truth.groundSpeed().inKnots() + noise(properties.speedNoiseKnots()));
    Double track = null;
    if (truth.trueTrack() != null) {
      track =
          Wgs84Geodesy.normalizeDegrees360(
              truth.trueTrack().inDegrees() + noise(properties.trackNoiseDegrees()));
    }

    ReceiverSite heardBy = receiver.get();
    double rangeNm = Wgs84Geodesy.distanceNauticalMiles(heardBy.position(), truth.position());
    return Optional.of(
        new SensorMeasurement(
            truth.time(),
            noisyPosition,
            baroMetres,
            geoMetres,
            speedKnots * KNOTS_TO_METRES_PER_SECOND,
            track,
            truth.verticalSpeedFpm() * FPM_TO_METRES_PER_SECOND,
            truth.onGround(),
            heardBy.id(),
            rangeNm));
  }

  /** Gaussian noise with the given standard deviation, clipped at {@link #NOISE_CLIP_SIGMAS}. */
  private double noise(double sigma) {
    if (sigma <= 0.0) {
      return 0.0;
    }
    double z = random.nextGaussian();
    double clipped = Math.max(-NOISE_CLIP_SIGMAS, Math.min(NOISE_CLIP_SIGMAS, z));
    return clipped * sigma;
  }
}
