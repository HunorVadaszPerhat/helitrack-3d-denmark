package dk.helitrack.adapter.in.simulator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import dk.helitrack.adapter.in.opensky.GeoBoundingBox;
import dk.helitrack.adapter.in.opensky.OpenSkyStateVectorMapper;
import dk.helitrack.domain.model.AltitudeUnit;
import dk.helitrack.domain.model.AttitudeProvenance;
import dk.helitrack.domain.model.AttitudeSample;
import dk.helitrack.domain.model.DomainValidationException;
import dk.helitrack.domain.model.GeometricAltitude;
import dk.helitrack.domain.model.GroundSpeed;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.RejectionCause;
import dk.helitrack.domain.model.RejectionCounter;
import dk.helitrack.domain.model.SpeedUnit;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.model.TrueTrack;
import dk.helitrack.domain.model.Wgs84Position;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Verifies Sub-Task 1.4.5 (Attitude and rotor data) and requirement HT-SIM-02:
 *
 * <ul>
 *   <li>JSON Schema and domain model refuse any attitude sample without a valid {@code provenance}
 *       field.
 *   <li>Simulated attitude and rotor speeds are unconditionally tagged {@code SIMULATED}.
 *   <li>Synthesized bank angle, pitch, yaw, and main/tail rotor speeds follow helicopter physics.
 * </ul>
 */
class AttitudeAndRotorDataTest {

  private static final Instant NOW = Instant.parse("2026-12-29T08:15:00Z");
  private static final Icao24 HELI = Icao24.of("458803");
  private static final Wgs84Position ESBJERG = Wgs84Position.of(55.5259, 8.5534);

  private final AttitudeSampleSchemaValidator validator = new AttitudeSampleSchemaValidator();
  private final HelicopterAttitudeSynthesizer synthesizer =
      new HelicopterAttitudeSynthesizer(SimulatorTrafficConfiguration.SIMULATED_SOURCE_ID);

  @Test
  void schemaRefusesAttitudeSampleWithoutProvenanceField() {
    String jsonWithoutProvenance =
        """
        {
          "icao24": "458803",
          "timeOfApplicability": "2026-12-29T08:15:00Z",
          "timeOfReceipt": "2026-12-29T08:15:00Z",
          "sourceId": "helitrack-simulator",
          "pitchDegrees": -4.8,
          "rollDegrees": 18.2,
          "yawDegrees": 90.0,
          "mainRotorSpeedPercent": 100.0,
          "tailRotorSpeedPercent": 100.0
        }
        """;

    List<String> errors = validator.validateJson(jsonWithoutProvenance);
    assertThat(errors).anyMatch(msg -> msg.contains("'provenance'"));

    assertThatThrownBy(() -> validator.validateAndParse(jsonWithoutProvenance))
        .isInstanceOf(DomainValidationException.class)
        .extracting(ex -> ((DomainValidationException) ex).rejectionCause())
        .isEqualTo(RejectionCause.MISSING_PROVENANCE);
  }

  @ParameterizedTest
  @ValueSource(strings = {"null", "\"\"", "\"LIVE\"", "\"ADSB\"", "\"UNKNOWN\""})
  void schemaRefusesNullBlankOrUnknownProvenanceValues(String badProvenanceJson) {
    String json =
        """
        {
          "icao24": "458803",
          "timeOfApplicability": "2026-12-29T08:15:00Z",
          "timeOfReceipt": "2026-12-29T08:15:00Z",
          "sourceId": "helitrack-simulator",
          "provenance": %s,
          "pitchDegrees": -4.8,
          "rollDegrees": 0.0,
          "yawDegrees": 90.0,
          "mainRotorSpeedPercent": 100.0,
          "tailRotorSpeedPercent": 100.0
        }
        """
            .formatted(badProvenanceJson);

    assertThat(validator.validateJson(json)).isNotEmpty();
    assertThatThrownBy(() -> validator.validateAndParse(json))
        .isInstanceOf(DomainValidationException.class)
        .extracting(ex -> ((DomainValidationException) ex).rejectionCause())
        .isEqualTo(RejectionCause.MISSING_PROVENANCE);
  }

  @Test
  void schemaRefusesOutOfRangeAnglesRotorSpeedsAndUnknownFields() {
    String badPitch =
        """
        {
          "icao24": "458803",
          "timeOfApplicability": "2026-12-29T08:15:00Z",
          "timeOfReceipt": "2026-12-29T08:15:00Z",
          "sourceId": "helitrack-simulator",
          "provenance": "SIMULATED",
          "pitchDegrees": 95.0,
          "rollDegrees": 0.0,
          "yawDegrees": 90.0,
          "mainRotorSpeedPercent": 100.0,
          "tailRotorSpeedPercent": 100.0
        }
        """;
    String extraField =
        """
        {
          "icao24": "458803",
          "timeOfApplicability": "2026-12-29T08:15:00Z",
          "timeOfReceipt": "2026-12-29T08:15:00Z",
          "sourceId": "helitrack-simulator",
          "provenance": "SIMULATED",
          "pitchDegrees": 0.0,
          "rollDegrees": 0.0,
          "yawDegrees": 90.0,
          "mainRotorSpeedPercent": 100.0,
          "tailRotorSpeedPercent": 100.0,
          "unexpectedField": true
        }
        """;

    assertThatThrownBy(() -> validator.validateAndParse(badPitch))
        .isInstanceOf(DomainValidationException.class)
        .extracting(ex -> ((DomainValidationException) ex).rejectionCause())
        .isEqualTo(RejectionCause.INVALID_ATTITUDE);

    assertThat(validator.validateJson(extraField))
        .anyMatch(msg -> msg.contains("unexpectedField"));
  }

  @Test
  void domainModelRefusesNullProvenanceAndDisguisedSimulatedSource() {
    SurveillanceSource simSource = SurveillanceSource.simulated("helitrack-simulator");

    assertThatThrownBy(
            () ->
                new AttitudeSample(
                    HELI, NOW, NOW, simSource, null, 0.0, 0.0, 90.0, 100.0, 100.0))
        .isInstanceOf(DomainValidationException.class)
        .extracting(ex -> ((DomainValidationException) ex).rejectionCause())
        .isEqualTo(RejectionCause.MISSING_PROVENANCE);

    assertThatThrownBy(
            () ->
                new AttitudeSample(
                    HELI,
                    NOW,
                    NOW,
                    simSource,
                    AttitudeProvenance.RECORDED,
                    0.0,
                    0.0,
                    90.0,
                    100.0,
                    100.0))
        .isInstanceOf(DomainValidationException.class)
        .extracting(ex -> ((DomainValidationException) ex).rejectionCause())
        .isEqualTo(RejectionCause.MISSING_PROVENANCE);
  }

  @Test
  void rateOneTurnAt120KnotsSynthesizesRealisticBankAngleAndSimulatedProvenance() {
    HelicopterKinematicState rightTurn =
        new HelicopterKinematicState(
            NOW,
            ESBJERG,
            GeometricAltitude.aboveMeanSeaLevel(1_500.0, AltitudeUnit.FEET),
            90.0,
            120.0,
            GroundSpeed.of(120.0, SpeedUnit.KNOTS),
            TrueTrack.ofDegrees(90.0),
            0.0,
            3.0, // rate-one right turn
            false,
            false);

    AttitudeSample sample = synthesizer.synthesize(HELI, rightTurn, NOW);

    assertThat(sample.provenance()).isEqualTo(AttitudeProvenance.SIMULATED);
    assertThat(sample.isSimulated()).isTrue();
    assertThat(sample.yawDegrees()).isCloseTo(90.0, within(1e-6));
    // Coordinated rate-one turn at 120 kt = 18.24 deg (within 0.5 deg of 18.2 deg).
    assertThat(sample.rollDegrees()).isCloseTo(18.24, within(0.1));
    // Forward cruise tilts rotor disc forward -> slight nose-down fuselage pitch.
    assertThat(sample.pitchDegrees()).isCloseTo(-4.8, within(0.1));
    assertThat(sample.mainRotorSpeedPercent()).isCloseTo(100.0, within(0.5));
    assertThat(sample.tailRotorSpeedPercent()).isEqualTo(sample.mainRotorSpeedPercent());
  }

  @Test
  void hoverAndParkedGroundStatesProduceExpectedPitchRollAndRotorSpeeds() {
    HelicopterKinematicState hovering =
        HelicopterKinematicState.initial(NOW, ESBJERG, 150.0, 270.0, 0.0, false);
    HelicopterKinematicState parked =
        HelicopterKinematicState.initial(NOW, ESBJERG, 0.0, 180.0, 0.0, true);

    AttitudeSample hoverSample = synthesizer.synthesize(HELI, hovering, NOW);
    AttitudeSample parkedSample = synthesizer.synthesize(HELI, parked, NOW);

    assertThat(hoverSample.pitchDegrees()).isCloseTo(2.0, within(1e-6));
    assertThat(hoverSample.rollDegrees()).isZero();
    assertThat(hoverSample.mainRotorSpeedPercent()).isCloseTo(100.0, within(0.1));

    assertThat(parkedSample.pitchDegrees()).isZero();
    assertThat(parkedSample.rollDegrees()).isZero();
    assertThat(parkedSample.mainRotorSpeedPercent()).isZero();
    assertThat(parkedSample.tailRotorSpeedPercent()).isZero();
  }

  @Test
  void allSimulatedAttitudeSamplesAcrossAllFiveScenariosPassSchemaAndRoundTrip() throws Exception {
    SimulationClock simClock = SimulationClock.manual(NOW, 1.0);
    SensorModelProperties sensorProps = SensorModelProperties.defaults();
    SensorModel sensorModel =
        new SensorModel(sensorProps, SeededRandomFactory.create(sensorProps.seed()));
    OpenSkyStateVectorMapper mapper =
        new OpenSkyStateVectorMapper(
            SurveillanceSource.simulated(SimulatorTrafficConfiguration.SIMULATED_SOURCE_ID),
            new RejectionCounter(),
            new SimpleMeterRegistry());
    SimulatedOpenSkyStateClient client =
        new SimulatedOpenSkyStateClient(
            DanishScenarioCatalog.loadAll(),
            sensorModel,
            mapper,
            simClock.asClock(),
            GeoBoundingBox.DENMARK);

    simClock.advanceSimulated(Duration.ofMinutes(5));
    List<AttitudeSample> samples = client.fetchAttitudeSamples();

    assertThat(samples).hasSize(6); // All 6 helicopters across the 5 Danish scenarios departed
    for (AttitudeSample sample : samples) {
      assertThat(sample.provenance()).isEqualTo(AttitudeProvenance.SIMULATED);
      String json = validator.toJson(sample);
      assertThat(validator.validateJson(json)).isEmpty();
      AttitudeSample parsed = validator.validateAndParse(json);
      assertThat(parsed).isEqualTo(sample);
    }
  }
}
