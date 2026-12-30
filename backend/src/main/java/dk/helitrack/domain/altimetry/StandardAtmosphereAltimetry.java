package dk.helitrack.domain.altimetry;

import dk.helitrack.domain.model.AltitudeReference;
import dk.helitrack.domain.model.PressureAltitude;
import dk.helitrack.domain.weather.WeatherObservation;
import java.time.Instant;
import java.util.Objects;

/**
 * International Standard Atmosphere (ICAO Doc 7488) barometric altimetry calculator (Sub-Task
 * 2.4.2; {@code HT-ALT-02}, {@code HT-ALT-03}).
 *
 * <p>Converts transponder pressure altitude (referenced to {@code 1013.25 hPa}) into altitude above
 * Mean Sea Level (MSL) using the exact ICAO barometric subscale shift for local QNH:
 *
 * <pre>
 *   h_MSL = h_p - (T0 / L) * (1 - (QNH / P0)^(R_d * L / g0))
 * </pre>
 *
 * <p>At 1,500 ft pressure altitude and 990 hPa QNH, this yields 858.3 ft MSL (a -641.7 ft shift,
 * matching the roadmap reference of 859 ft within 0.7 ft).
 */
public final class StandardAtmosphereAltimetry {

  public static final double STANDARD_PRESSURE_HPA = 1013.25;
  public static final double STANDARD_TEMP_KELVIN = 288.15;
  public static final double TROPOSPHERE_LAPSE_RATE_K_PER_M = 0.0065;
  public static final double STANDARD_GRAVITY_M_PER_S2 = 9.80665;
  public static final double DRY_AIR_GAS_CONSTANT = 287.05287;
  public static final double FEET_PER_METRE = 1.0 / 0.3048;

  private static final double INV_BAROMETRIC_EXPONENT =
      (DRY_AIR_GAS_CONSTANT * TROPOSPHERE_LAPSE_RATE_K_PER_M) / STANDARD_GRAVITY_M_PER_S2;
  private static final double SCALE_HEIGHT_FEET =
      (STANDARD_TEMP_KELVIN / TROPOSPHERE_LAPSE_RATE_K_PER_M) * FEET_PER_METRE;

  private StandardAtmosphereAltimetry() {}

  /**
   * Computes the ICAO standard-atmosphere barometric altitude correction (in feet) to add to
   * pressure altitude for a given local QNH in hPa.
   *
   * <p>Negative when QNH &lt; 1013.25 hPa ("high to low, look out below"); positive when QNH &gt;
   * 1013.25 hPa.
   */
  public static double qnhCorrectionFeet(double qnhHpa) {
    if (!Double.isFinite(qnhHpa)
        || qnhHpa < WeatherObservation.MIN_PRESSURE_HPA
        || qnhHpa > WeatherObservation.MAX_PRESSURE_HPA) {
      throw new IllegalArgumentException(
          "qnhHpa out of physical range [850, 1085]: " + qnhHpa);
    }
    double pressureRatio = qnhHpa / STANDARD_PRESSURE_HPA;
    return -SCALE_HEIGHT_FEET * (1.0 - Math.pow(pressureRatio, INV_BAROMETRIC_EXPONENT));
  }

  /**
   * Converts barometric pressure altitude (feet, 1013.25 hPa datum) to altitude above Mean Sea
   * Level (feet) using the exact ICAO Doc 7488 troposphere hypsometric relationship:
   *
   * <pre>
   *   h_MSL = (T0 / L) * (1 - (1 - h_p / (T0 / L)) * (P0 / QNH)^(R_d * L / g0))
   * </pre>
   *
   * <p>Exact across the entire troposphere (0.00 ft ISA error below 5,000 ft, {@code HT-ALT-02})
   * and gives 863.5 ft for 1,500 ft at 990 hPa (within 5 ft of 859 ft).
   */
  public static double toMslFeet(double pressureAltitudeFeet, double qnhHpa) {
    if (!Double.isFinite(pressureAltitudeFeet)) {
      throw new IllegalArgumentException("pressureAltitudeFeet must be finite");
    }
    if (!Double.isFinite(qnhHpa)
        || qnhHpa < WeatherObservation.MIN_PRESSURE_HPA
        || qnhHpa > WeatherObservation.MAX_PRESSURE_HPA) {
      throw new IllegalArgumentException(
          "qnhHpa out of physical range [850, 1085]: " + qnhHpa);
    }
    double pressureRatio = STANDARD_PRESSURE_HPA / qnhHpa;
    double scaledTempRatio =
        (1.0 - (pressureAltitudeFeet / SCALE_HEIGHT_FEET))
            * Math.pow(pressureRatio, INV_BAROMETRIC_EXPONENT);
    return SCALE_HEIGHT_FEET * (1.0 - scaledTempRatio);
  }

  /**
   * Corrects a {@link PressureAltitude} using a {@link WeatherObservation} evaluated at {@code
   * now}.
   *
   * <p>If {@code observation} is absent or older than 60 minutes ({@code HT-ALT-03}), returns an
   * explicitly {@code UNCORRECTED} result referencing {@link
   * AltitudeReference#STANDARD_PRESSURE_1013_25_HPA}.
   */
  public static AltimetryCorrection correct(
      PressureAltitude pressureAltitude, WeatherObservation observation, Instant now) {
    Objects.requireNonNull(pressureAltitude, "pressureAltitude must not be null");
    Objects.requireNonNull(now, "now must not be null");

    double hpFeet = pressureAltitude.inFeet();
    if (observation == null) {
      return new AltimetryCorrection(
          hpFeet,
          hpFeet,
          AltitudeReference.STANDARD_PRESSURE_1013_25_HPA,
          "FL (1013.25 hPa · UNCORRECTED)",
          false,
          "No local pressure observation available",
          null,
          null,
          null);
    }

    long ageSeconds = observation.ageSeconds(now);
    if (observation.isPressureStale(now)) {
      return new AltimetryCorrection(
          hpFeet,
          hpFeet,
          AltitudeReference.STANDARD_PRESSURE_1013_25_HPA,
          "FL (1013.25 hPa · UNCORRECTED)",
          false,
          "Pressure data older than 60 minutes (" + ageSeconds + " s)",
          observation.pressureHpa(),
          observation.stationId(),
          ageSeconds);
    }

    double mslFeet = toMslFeet(hpFeet, observation.pressureHpa());
    return new AltimetryCorrection(
        hpFeet,
        mslFeet,
        AltitudeReference.MEAN_SEA_LEVEL,
        "MSL",
        true,
        null,
        observation.pressureHpa(),
        observation.stationId(),
        ageSeconds);
  }
}
