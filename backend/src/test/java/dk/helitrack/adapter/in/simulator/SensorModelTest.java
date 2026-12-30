package dk.helitrack.adapter.in.simulator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.Wgs84Position;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * Verifies Sub-Task 1.4.3 sensor imperfections: bounded Gaussian noise, reporting delay, random
 * and burst dropouts, and radio-horizon coverage limits.
 */
class SensorModelTest {

  private static final Instant NOW = Instant.parse("2026-12-29T08:00:00Z");
  private static final Icao24 AIRCRAFT = Icao24.of("458801");
  private static final ReceiverSite ESBJERG = new ReceiverSite("esbjerg", 55.5259, 8.5534, 100.0);
  private static final double FEET_TO_METRES = 0.3048;

  private static HelicopterKinematicState truthAt(Wgs84Position position, double altitudeFeet) {
    return HelicopterKinematicState.initial(NOW, position, altitudeFeet, 270.0, 120.0, false);
  }

  /** A point {@code nm} nautical miles due west of Esbjerg. */
  private static Wgs84Position westOfEsbjerg(double nm) {
    return Wgs84Geodesy.displace(ESBJERG.position(), 0.0, -nm * Wgs84Geodesy.METRES_PER_NAUTICAL_MILE);
  }

  private static SensorModel modelWith(SensorModelProperties properties) {
    return new SensorModel(properties, new Random(properties.seed()));
  }

  private static SensorModelProperties near(SensorModelProperties base) {
    return base.withReceivers(List.of(ESBJERG));
  }

  @Test
  void noiseIsUnbiasedBoundedAndMatchesConfiguredStandardDeviation() {
    SensorModel model =
        modelWith(near(SensorModelProperties.ideal().withNoise(10.0, 25.0, 1.0, 1.0)));
    Wgs84Position truthPosition = westOfEsbjerg(10.0);
    HelicopterKinematicState truth = truthAt(truthPosition, 1_500.0);

    int samples = 20_000;
    double radialSum = 0.0;
    double radialMax = 0.0;
    double altitudeSum = 0.0;
    double altitudeSquares = 0.0;
    for (int i = 0; i < samples; i++) {
      SensorMeasurement m = model.sense(AIRCRAFT, truth, NOW).orElseThrow();
      double radial = Wgs84Geodesy.distanceMetres(truthPosition, m.position());
      radialSum += radial;
      radialMax = Math.max(radialMax, radial);
      double altitudeErrorFeet = m.baroAltitudeMetres() / FEET_TO_METRES - 1_500.0;
      altitudeSum += altitudeErrorFeet;
      altitudeSquares += altitudeErrorFeet * altitudeErrorFeet;
    }

    // Radial error of two independent N(0, sigma) axes is Rayleigh: mean = sigma * sqrt(pi / 2).
    assertThat(radialSum / samples).isCloseTo(10.0 * Math.sqrt(Math.PI / 2.0), within(0.3));
    // Each axis is clipped at 4 sigma, so the radius can never exceed 4 * sigma * sqrt(2).
    assertThat(radialMax).isLessThanOrEqualTo(4.0 * 10.0 * Math.sqrt(2.0) + 0.5);
    double altitudeMean = altitudeSum / samples;
    double altitudeStdDev = Math.sqrt(altitudeSquares / samples - altitudeMean * altitudeMean);
    assertThat(altitudeMean).isCloseTo(0.0, within(0.6));
    assertThat(altitudeStdDev).isCloseTo(25.0, within(0.8));
  }

  @Test
  void idealSensorReproducesTruthInSensorUnitsAndGeometricAltitudeIncludesGeoidSeparation() {
    SensorModel model = modelWith(near(SensorModelProperties.ideal()));
    Wgs84Position position = westOfEsbjerg(10.0);

    SensorMeasurement m = model.sense(AIRCRAFT, truthAt(position, 1_500.0), NOW).orElseThrow();

    assertThat(m.position()).isEqualTo(position);
    assertThat(m.baroAltitudeMetres()).isCloseTo(1_500.0 * FEET_TO_METRES, within(1e-6));
    assertThat(m.geometricAltitudeMetres())
        .isCloseTo(1_500.0 * FEET_TO_METRES + 37.0, within(1e-6));
    assertThat(m.groundSpeedMetresPerSecond()).isCloseTo(120.0 * 1852.0 / 3600.0, within(1e-6));
    assertThat(m.trueTrackDegrees()).isCloseTo(270.0, within(1e-6));
    assertThat(m.receiverId()).isEqualTo("esbjerg");
    assertThat(m.rangeNauticalMiles()).isCloseTo(10.0, within(0.05));
  }

  @Test
  void lowPressureRaisesThePressureAltitudeReadingByAbout27FeetPerHectopascal() {
    SensorModel model = modelWith(near(SensorModelProperties.ideal().withQnh(990.0)));

    SensorMeasurement m =
        model.sense(AIRCRAFT, truthAt(westOfEsbjerg(10.0), 1_000.0), NOW).orElseThrow();

    double expectedFeet = 1_000.0 + (1013.25 - 990.0) * 27.0;
    assertThat(m.baroAltitudeMetres() / FEET_TO_METRES).isCloseTo(expectedFeet, within(1e-6));
    // Geometric altitude does not depend on air pressure.
    assertThat(m.geometricAltitudeMetres())
        .isCloseTo(1_000.0 * FEET_TO_METRES + 37.0, within(1e-6));
  }

  @Test
  void drawnLatencyStaysBetweenBaseDelayAndBaseDelayPlusJitter() {
    SensorModel model =
        modelWith(
            SensorModelProperties.ideal()
                .withDelay(Duration.ofMillis(800), Duration.ofMillis(400)));

    Duration min = Duration.ofDays(1);
    Duration max = Duration.ZERO;
    long totalNanos = 0;
    int draws = 10_000;
    for (int i = 0; i < draws; i++) {
      Duration latency = model.drawLatency();
      min = latency.compareTo(min) < 0 ? latency : min;
      max = latency.compareTo(max) > 0 ? latency : max;
      totalNanos += latency.toNanos();
    }

    assertThat(min).isGreaterThanOrEqualTo(Duration.ofMillis(800));
    assertThat(max).isLessThan(Duration.ofMillis(1_200));
    assertThat(Duration.ofNanos(totalNanos / draws).toMillis()).isCloseTo(1_000L, within(15L));
  }

  @Test
  void randomDropoutRateMatchesConfiguredProbability() {
    SensorModel model =
        modelWith(near(SensorModelProperties.ideal().withDropout(0.10, Duration.ZERO)));
    HelicopterKinematicState truth = truthAt(westOfEsbjerg(10.0), 1_500.0);

    int calls = 20_000;
    int dropped = 0;
    for (int i = 0; i < calls; i++) {
      if (model.sense(AIRCRAFT, truth, NOW).isEmpty()) {
        dropped++;
      }
    }

    assertThat(dropped / (double) calls).isCloseTo(0.10, within(0.01));
  }

  @Test
  void burstDropoutSilencesTheAircraftForTheWholeBurstThenResumes() {
    SensorModel model =
        modelWith(near(SensorModelProperties.ideal().withDropout(0.5, Duration.ofSeconds(8))));
    HelicopterKinematicState truth = truthAt(westOfEsbjerg(10.0), 1_500.0);

    Instant t = NOW;
    while (model.sense(AIRCRAFT, truth, t).isPresent()) {
      t = t.plusSeconds(1);
    }
    Instant dropStart = t;

    for (int k = 1; k < 8; k++) {
      assertThat(model.sense(AIRCRAFT, truth, dropStart.plusSeconds(k)))
          .as("still silent %d s into the burst", k)
          .isEmpty();
    }
    int heardAfterBurst = 0;
    for (int k = 8; k < 60; k++) {
      if (model.sense(AIRCRAFT, truth, dropStart.plusSeconds(k)).isPresent()) {
        heardAfterBurst++;
      }
    }
    assertThat(heardAfterBurst).isPositive();
  }

  @Test
  void helicopterAt1500FeetIsHeardAt55NauticalMilesButNotAt65() {
    SensorModel model = modelWith(near(SensorModelProperties.ideal()));

    assertThat(model.isCovered(westOfEsbjerg(55.0), 1_500.0)).isTrue();
    assertThat(model.isCovered(westOfEsbjerg(65.0), 1_500.0)).isFalse();
  }

  @Test
  void tyraEastAt128NauticalMilesIsHiddenAt1500FeetAndVisibleHighUp() {
    SensorModel model = modelWith(near(SensorModelProperties.ideal()));
    Wgs84Position tyra = westOfEsbjerg(128.0);

    assertThat(model.isCovered(tyra, 1_500.0)).isFalse();
    assertThat(model.isCovered(tyra, 8_000.0)).isFalse();
    assertThat(model.isCovered(tyra, 9_500.0)).isTrue();
    assertThat(model.sense(AIRCRAFT, truthAt(tyra, 1_500.0), NOW)).isEmpty();
  }

  @Test
  void aPlatformReceiverRestoresCoverageOffshore() {
    ReceiverSite platform =
        new ReceiverSite(
            "platform",
            westOfEsbjerg(118.0).latitudeDegrees(),
            westOfEsbjerg(118.0).longitudeDegrees(),
            150.0);
    SensorModel model =
        modelWith(SensorModelProperties.ideal().withReceivers(List.of(ESBJERG, platform)));

    Optional<SensorMeasurement> heard =
        model.sense(AIRCRAFT, truthAt(westOfEsbjerg(128.0), 1_500.0), NOW);

    assertThat(heard).isPresent();
    assertThat(heard.get().receiverId()).isEqualTo("platform");
    assertThat(heard.get().rangeNauticalMiles()).isCloseTo(10.0, within(0.2));
  }

  @Test
  void receiverSensitivityCapAppliesEvenWhenLineOfSightWouldAllowMore() {
    SensorModelProperties capped =
        new SensorModelProperties(
            0.0,
            0.0,
            0.0,
            0.0,
            Duration.ZERO,
            Duration.ZERO,
            0.0,
            Duration.ZERO,
            40.0,
            1013.25,
            37.0,
            1L,
            List.of(ESBJERG));
    SensorModel model = modelWith(capped);

    assertThat(model.isCovered(westOfEsbjerg(35.0), 1_500.0)).isTrue();
    assertThat(model.isCovered(westOfEsbjerg(45.0), 1_500.0)).isFalse();
  }

  @Test
  void sameSeedProducesIdenticalMeasurementSequences() {
    SensorModelProperties props = near(SensorModelProperties.defaults());
    HelicopterKinematicState truth = truthAt(westOfEsbjerg(10.0), 1_500.0);
    List<Object> first = new ArrayList<>();
    List<Object> second = new ArrayList<>();

    SensorModel a = modelWith(props);
    SensorModel b = modelWith(props);
    for (int i = 0; i < 200; i++) {
      first.add(a.sense(AIRCRAFT, truth, NOW.plusSeconds(i)));
      second.add(b.sense(AIRCRAFT, truth, NOW.plusSeconds(i)));
      first.add(a.drawLatency());
      second.add(b.drawLatency());
    }

    assertThat(first).isEqualTo(second);
  }

  @Test
  void invalidConfigurationIsRejectedAtStartup() {
    org.assertj.core.api.Assertions.assertThatThrownBy(
            () -> SensorModelProperties.ideal().withDropout(1.5, Duration.ZERO))
        .isInstanceOf(IllegalArgumentException.class);
    org.assertj.core.api.Assertions.assertThatThrownBy(
            () -> SensorModelProperties.ideal().withNoise(-1.0, 0, 0, 0))
        .isInstanceOf(IllegalArgumentException.class);
    org.assertj.core.api.Assertions.assertThatThrownBy(
            () -> SensorModelProperties.ideal().withDelay(Duration.ofSeconds(-1), Duration.ZERO))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
