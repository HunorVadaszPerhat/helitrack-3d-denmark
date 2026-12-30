package dk.helitrack.adapter.in.simulator;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Tunable imperfections of the simulated surveillance sensor (Sub-Task 1.4.3).
 *
 * <p>Defaults approximate a healthy ADS-B ground station: roughly 10 m position scatter, a few
 * tens of feet of altitude scatter, about half a second of processing and network latency, and
 * occasional lost reports. Every value can be overridden under {@code
 * helitrack.simulator.sensor.*}.
 *
 * @param positionNoiseMetres standard deviation of horizontal error per axis (north and east)
 * @param altitudeNoiseFeet standard deviation of barometric and geometric altitude error
 * @param speedNoiseKnots standard deviation of ground speed error
 * @param trackNoiseDegrees standard deviation of true track error
 * @param baseDelay fixed age of a report when it arrives (processing plus transport)
 * @param delayJitter extra random age, uniform between zero and this value
 * @param dropoutProbability chance that a covered aircraft produces no report in one poll
 * @param burstDuration silence after a dropout starts, modelling fades and shadowing (zero = one
 *     poll only)
 * @param maxRangeNm receiver sensitivity ceiling regardless of line of sight
 * @param qnhHpa local sea-level pressure; pressure altitude differs from true altitude by about
 *     27 ft per hPa from the 1013.25 hPa standard
 * @param geoidSeparationMetres height of mean sea level above the WGS-84 ellipsoid (approximate
 *     value for Denmark) used to derive geometric altitude
 * @param seed seed of the random source so repeated runs can be reproduced
 * @param receivers ground receivers; an empty list selects {@link
 *     ReceiverSite#DEFAULT_COASTAL_NETWORK}
 */
public record SensorModelProperties(
    @DefaultValue("10.0") double positionNoiseMetres,
    @DefaultValue("25.0") double altitudeNoiseFeet,
    @DefaultValue("1.0") double speedNoiseKnots,
    @DefaultValue("1.0") double trackNoiseDegrees,
    @DefaultValue("PT0.5S") Duration baseDelay,
    @DefaultValue("PT0.5S") Duration delayJitter,
    @DefaultValue("0.03") double dropoutProbability,
    @DefaultValue("PT8S") Duration burstDuration,
    @DefaultValue("250.0") double maxRangeNm,
    @DefaultValue("1013.25") double qnhHpa,
    @DefaultValue("37.0") double geoidSeparationMetres,
    @DefaultValue("20261229") long seed,
    List<ReceiverSite> receivers) {

  /** Feet of pressure altitude per hectopascal near sea level (common rule of thumb). */
  public static final double FEET_PER_HPA = 27.0;

  /** ICAO standard sea-level pressure in hectopascals. */
  public static final double STANDARD_PRESSURE_HPA = 1013.25;

  public SensorModelProperties {
    requireNonNegative(positionNoiseMetres, "positionNoiseMetres");
    requireNonNegative(altitudeNoiseFeet, "altitudeNoiseFeet");
    requireNonNegative(speedNoiseKnots, "speedNoiseKnots");
    requireNonNegative(trackNoiseDegrees, "trackNoiseDegrees");
    baseDelay = baseDelay != null ? baseDelay : Duration.ZERO;
    delayJitter = delayJitter != null ? delayJitter : Duration.ZERO;
    burstDuration = burstDuration != null ? burstDuration : Duration.ZERO;
    if (baseDelay.isNegative() || delayJitter.isNegative() || burstDuration.isNegative()) {
      throw new IllegalArgumentException("delays and burst duration must not be negative");
    }
    if (!(dropoutProbability >= 0.0 && dropoutProbability <= 1.0)) {
      throw new IllegalArgumentException(
          "dropoutProbability must be within [0, 1]: " + dropoutProbability);
    }
    if (!(maxRangeNm > 0.0)) {
      throw new IllegalArgumentException("maxRangeNm must be > 0: " + maxRangeNm);
    }
    if (!(qnhHpa > 800.0 && qnhHpa < 1100.0)) {
      throw new IllegalArgumentException("qnhHpa outside plausible range: " + qnhHpa);
    }
    if (!Double.isFinite(geoidSeparationMetres)) {
      throw new IllegalArgumentException("geoidSeparationMetres must be finite");
    }
    receivers =
        (receivers == null || receivers.isEmpty())
            ? ReceiverSite.DEFAULT_COASTAL_NETWORK
            : List.copyOf(receivers);
  }

  /** Defaults used when no configuration is supplied. */
  public static SensorModelProperties defaults() {
    return new SensorModelProperties(
        10.0,
        25.0,
        1.0,
        1.0,
        Duration.ofMillis(500),
        Duration.ofMillis(500),
        0.03,
        Duration.ofSeconds(8),
        250.0,
        STANDARD_PRESSURE_HPA,
        37.0,
        20261229L,
        List.of());
  }

  /** A perfect sensor: no noise, no delay, no dropouts. Coverage limits still apply. */
  public static SensorModelProperties ideal() {
    return new SensorModelProperties(
        0.0,
        0.0,
        0.0,
        0.0,
        Duration.ZERO,
        Duration.ZERO,
        0.0,
        Duration.ZERO,
        250.0,
        STANDARD_PRESSURE_HPA,
        37.0,
        1L,
        List.of());
  }

  public SensorModelProperties withReceivers(List<ReceiverSite> newReceivers) {
    return new SensorModelProperties(
        positionNoiseMetres,
        altitudeNoiseFeet,
        speedNoiseKnots,
        trackNoiseDegrees,
        baseDelay,
        delayJitter,
        dropoutProbability,
        burstDuration,
        maxRangeNm,
        qnhHpa,
        geoidSeparationMetres,
        seed,
        newReceivers);
  }

  public SensorModelProperties withDropout(double probability, Duration burst) {
    return new SensorModelProperties(
        positionNoiseMetres,
        altitudeNoiseFeet,
        speedNoiseKnots,
        trackNoiseDegrees,
        baseDelay,
        delayJitter,
        probability,
        burst,
        maxRangeNm,
        qnhHpa,
        geoidSeparationMetres,
        seed,
        receivers);
  }

  public SensorModelProperties withDelay(Duration newBaseDelay, Duration newJitter) {
    return new SensorModelProperties(
        positionNoiseMetres,
        altitudeNoiseFeet,
        speedNoiseKnots,
        trackNoiseDegrees,
        newBaseDelay,
        newJitter,
        dropoutProbability,
        burstDuration,
        maxRangeNm,
        qnhHpa,
        geoidSeparationMetres,
        seed,
        receivers);
  }

  public SensorModelProperties withNoise(
      double positionMetres, double altitudeFeet, double speedKnots, double trackDegrees) {
    return new SensorModelProperties(
        positionMetres,
        altitudeFeet,
        speedKnots,
        trackDegrees,
        baseDelay,
        delayJitter,
        dropoutProbability,
        burstDuration,
        maxRangeNm,
        qnhHpa,
        geoidSeparationMetres,
        seed,
        receivers);
  }

  public SensorModelProperties withQnh(double newQnhHpa) {
    return new SensorModelProperties(
        positionNoiseMetres,
        altitudeNoiseFeet,
        speedNoiseKnots,
        trackNoiseDegrees,
        baseDelay,
        delayJitter,
        dropoutProbability,
        burstDuration,
        maxRangeNm,
        newQnhHpa,
        geoidSeparationMetres,
        seed,
        receivers);
  }

  private static void requireNonNegative(double value, String name) {
    if (!(value >= 0.0) || !Double.isFinite(value)) {
      throw new IllegalArgumentException(name + " must be finite and >= 0: " + value);
    }
  }
}
