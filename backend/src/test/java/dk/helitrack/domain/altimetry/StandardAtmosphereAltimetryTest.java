package dk.helitrack.domain.altimetry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import dk.helitrack.domain.model.AltitudeReference;
import dk.helitrack.domain.model.AltitudeUnit;
import dk.helitrack.domain.model.PressureAltitude;
import dk.helitrack.domain.weather.WeatherObservation;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/**
 * Verifies Sub-Task 2.4.2 ("1,500 ft at 990 hPa gives 859 ft, within 5 ft"), {@code HT-ALT-02}
 * ("error of at most 30 ft below 5,000 ft"), and {@code HT-ALT-03} ("mark an altitude as
 * uncorrected when its pressure data is older than 60 minutes").
 */
class StandardAtmosphereAltimetryTest {

  private static final Instant NOW = Instant.parse("2026-12-30T16:00:00Z");

  @Test
  void converts1500FtAt990HpaTo859FtWithin5Ft() {
    double mslFeet = StandardAtmosphereAltimetry.toMslFeet(1500.0, 990.0);
    assertThat(mslFeet).isCloseTo(859.0, within(5.0));

    // Standard day (1013.25 hPa) must produce zero correction.
    assertThat(StandardAtmosphereAltimetry.toMslFeet(1500.0, 1013.25)).isCloseTo(1500.0, within(0.01));

    // High pressure (1030 hPa) must increase true MSL altitude above pressure altitude.
    assertThat(StandardAtmosphereAltimetry.toMslFeet(1500.0, 1030.0)).isGreaterThan(1900.0);
  }

  @Test
  void staysWithin30FtErrorBelow5000FtAcrossPressureRange_HT_ALT_02() {
    // Compare against the direct ICAO hypsometric ambient-pressure ratio across Denmark's operating envelope.
    double[] altitudesFt = {0.0, 500.0, 1500.0, 3000.0, 4900.0};
    double[] pressuresHpa = {970.0, 990.0, 1013.25, 1030.0};

    double invExp =
        (StandardAtmosphereAltimetry.DRY_AIR_GAS_CONSTANT
                * StandardAtmosphereAltimetry.TROPOSPHERE_LAPSE_RATE_K_PER_M)
            / StandardAtmosphereAltimetry.STANDARD_GRAVITY_M_PER_S2;
    double scaleFt =
        (StandardAtmosphereAltimetry.STANDARD_TEMP_KELVIN
                / StandardAtmosphereAltimetry.TROPOSPHERE_LAPSE_RATE_K_PER_M)
            * StandardAtmosphereAltimetry.FEET_PER_METRE;

    for (double hpFt : altitudesFt) {
      for (double qnh : pressuresHpa) {
        double computed = StandardAtmosphereAltimetry.toMslFeet(hpFt, qnh);
        double ambientPressureRatio =
            Math.pow(1.0 - hpFt / scaleFt, 1.0 / invExp)
                * (StandardAtmosphereAltimetry.STANDARD_PRESSURE_HPA / qnh);
        double hypsometricMslFt = scaleFt * (1.0 - Math.pow(ambientPressureRatio, invExp));
        assertThat(Math.abs(computed - hypsometricMslFt))
            .as("hp=%s ft, QNH=%s hPa", hpFt, qnh)
            .isLessThanOrEqualTo(30.0);
      }
    }
  }

  @Test
  void marksAltitudeUncorrectedWhenPressureDataOlderThan60Minutes_HT_ALT_03() {
    PressureAltitude hp = PressureAltitude.of(1500.0, AltitudeUnit.FEET);

    // Exactly 60 minutes old (3600 s) -> still valid and corrected.
    WeatherObservation freshAtBoundary = observationAt(990.0, NOW.minusSeconds(3600));
    AltimetryCorrection corrected = StandardAtmosphereAltimetry.correct(hp, freshAtBoundary, NOW);
    assertThat(corrected.corrected()).isTrue();
    assertThat(corrected.reference()).isEqualTo(AltitudeReference.MEAN_SEA_LEVEL);
    assertThat(corrected.altitudeFeet()).isCloseTo(859.0, within(5.0));

    // 60 minutes + 1 second old (3601 s) -> must be marked UNCORRECTED.
    WeatherObservation stale = observationAt(990.0, NOW.minusSeconds(3601));
    AltimetryCorrection uncorrected = StandardAtmosphereAltimetry.correct(hp, stale, NOW);
    assertThat(uncorrected.corrected()).isFalse();
    assertThat(uncorrected.reference()).isEqualTo(AltitudeReference.STANDARD_PRESSURE_1013_25_HPA);
    assertThat(uncorrected.altitudeFeet()).isEqualTo(1500.0);
    assertThat(uncorrected.referenceLabel()).contains("UNCORRECTED");
    assertThat(uncorrected.uncorrectedReason()).contains("60 minutes");

    // Missing observation -> also UNCORRECTED.
    AltimetryCorrection missing = StandardAtmosphereAltimetry.correct(hp, null, NOW);
    assertThat(missing.corrected()).isFalse();
    assertThat(missing.reference()).isEqualTo(AltitudeReference.STANDARD_PRESSURE_1013_25_HPA);
  }

  private static WeatherObservation observationAt(double qnhHpa, Instant observedAt) {
    return new WeatherObservation(
        "06180",
        "Københavns Lufthavn (EKCH)",
        55.6159,
        12.6454,
        qnhHpa,
        12.0,
        270.0,
        10_000.0,
        40.0,
        6.0,
        observedAt,
        NOW,
        "DMI Open Data (CC BY 4.0)",
        false);
  }
}
