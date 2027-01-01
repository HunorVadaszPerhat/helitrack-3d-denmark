package dk.helitrack.adapter.out.messaging;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.protobuf.CodedOutputStream;
import dk.helitrack.adapter.out.messaging.proto.v1.AlertLifecycleState;
import dk.helitrack.adapter.out.messaging.proto.v1.AlertSeverity;
import dk.helitrack.adapter.out.messaging.proto.v1.AlertTransitionEvent;
import dk.helitrack.adapter.out.messaging.proto.v1.AlertType;
import dk.helitrack.adapter.out.messaging.proto.v1.DataProvenance;
import dk.helitrack.adapter.out.messaging.proto.v1.SurveillanceRawEvent;
import dk.helitrack.adapter.out.messaging.proto.v1.TrackStateEvent;
import dk.helitrack.domain.model.AltitudeUnit;
import dk.helitrack.domain.model.Callsign;
import dk.helitrack.domain.model.GeometricAltitude;
import dk.helitrack.domain.model.GroundSpeed;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.PressureAltitude;
import dk.helitrack.domain.model.ReportQuality;
import dk.helitrack.domain.model.SpeedUnit;
import dk.helitrack.domain.model.Squawk;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.model.TrackState;
import dk.helitrack.domain.model.TrueTrack;
import dk.helitrack.domain.model.VerticalRate;
import dk.helitrack.domain.model.Wgs84Position;
import java.io.ByteArrayOutputStream;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Verifies versioned Protobuf v1 wire serialization and forward/backward compatibility (Sub-Task
 * 2.1.2, ADR-0006):
 *
 * <ul>
 *   <li>Lossless domain round-trip for {@code SurveillanceRawEvent}, {@code TrackStateEvent}, and
 *       {@code AlertTransitionEvent}.
 *   <li><b>Last month's consumer still reads today's event:</b> wire payloads containing newly
 *       added future fields (e.g. tag 15 {@code barometric_vertical_rate_fpm}, tag 16 {@code
 *       operator_tag}) are parsed cleanly by the v1.0 consumer without data loss.
 *   <li><b>Today's consumer still reads last month's event:</b> minimal older payloads omitting
 *       optional fields deserialize cleanly with absent optional presence (never confused with 0).
 * </ul>
 */
class ProtobufEventCompatibilityTest {

  private static PositionReport sampleEsbjergShuttleReport() {
    return new PositionReport(
        Icao24.of("458801"),
        Instant.parse("2026-12-30T08:15:30.250Z"),
        Instant.parse("2026-12-30T08:15:30.600Z"),
        SurveillanceSource.simulated("simulator-coast-ekeb"),
        new Wgs84Position(55.5259, 8.5534),
        PressureAltitude.of(1500.0, AltitudeUnit.FEET),
        GeometricAltitude.aboveEllipsoid(1620.0, AltitudeUnit.FEET),
        Callsign.of("SIMH145A"),
        Squawk.of("7000"),
        GroundSpeed.of(132.5, SpeedUnit.KNOTS),
        TrueTrack.ofDegrees(276.0),
        VerticalRate.ofFeetPerMinute(-640),
        ReportQuality.of(8, 9, 3, false));
  }

  @Test
  @DisplayName("PositionReport and TrackState round-trip losslessly through Protobuf v1 bytes")
  void domainModelsRoundTripLosslesslyThroughProtobufV1() throws Exception {
    PositionReport original = sampleEsbjergShuttleReport();
    TrackState originalState = TrackState.initialize(original);
    Instant emittedAt = Instant.parse("2026-12-30T08:15:30.700Z");

    byte[] rawBytes = SurveillanceEventMapper.toProto(original).toByteArray();
    SurveillanceRawEvent decodedRaw = SurveillanceRawEvent.parseFrom(rawBytes);
    PositionReport roundTrippedReport = SurveillanceEventMapper.toDomain(decodedRaw);

    assertThat(decodedRaw.getSchemaVersion()).isEqualTo(SurveillanceEventMapper.SCHEMA_VERSION_V1);
    assertThat(roundTrippedReport).isEqualTo(original);

    byte[] stateBytes = SurveillanceEventMapper.toProto(originalState, emittedAt).toByteArray();
    TrackStateEvent decodedState = TrackStateEvent.parseFrom(stateBytes);
    TrackState roundTrippedState = SurveillanceEventMapper.toDomain(decodedState);

    assertThat(decodedState.getEmittedAtEpochMs()).isEqualTo(emittedAt.toEpochMilli());
    assertThat(roundTrippedState).isEqualTo(originalState);

    AlertTransitionEvent alert =
        AlertTransitionEvent.newBuilder()
            .setSchemaVersion(SurveillanceEventMapper.SCHEMA_VERSION_V1)
            .setAlertId("ALT-EKCH-001")
            .setIcao24("458801")
            .setAlertType(AlertType.ALERT_TYPE_AIRSPACE)
            .setSeverity(AlertSeverity.ALERT_SEVERITY_WARNING)
            .setPreviousState(AlertLifecycleState.ALERT_LIFECYCLE_STATE_UNSPECIFIED)
            .setCurrentState(AlertLifecycleState.ALERT_LIFECYCLE_STATE_ACTIVE)
            .setCause("Entered EKCH CTR below 1,500 ft MSL")
            .setOccurredAtEpochMs(emittedAt.toEpochMilli())
            .setProvenance(DataProvenance.DATA_PROVENANCE_SIMULATED)
            .build();
    AlertTransitionEvent decodedAlert = AlertTransitionEvent.parseFrom(alert.toByteArray());
    assertThat(decodedAlert).isEqualTo(alert);
  }

  @Test
  @DisplayName(
      "Last month's v1.0 consumer reads today's v1.1 event containing newly added optional fields")
  void lastMonthsConsumerStillReadsTodaysEventWithAdditionalFields() throws Exception {
    PositionReport baseReport = sampleEsbjergShuttleReport();
    SurveillanceRawEvent v1Event =
        SurveillanceEventMapper.toProto(baseReport).toBuilder().setSchemaVersion("1.1").build();

    // Simulate a newer ("today's") producer appending two additive optional fields not yet known
    // to last month's v1.0 consumer:
    //   tag 15: optional double barometric_vertical_rate_fpm = -450.0;
    //   tag 16: optional string operator_tag = "OFFSHORE-NORTH-SEA";
    ByteArrayOutputStream wireBuffer = new ByteArrayOutputStream();
    wireBuffer.write(v1Event.toByteArray());
    CodedOutputStream extraFields = CodedOutputStream.newInstance(wireBuffer);
    extraFields.writeDouble(15, -450.0);
    extraFields.writeString(16, "OFFSHORE-NORTH-SEA");
    extraFields.flush();

    byte[] todaysEventBytes = wireBuffer.toByteArray();

    // Last month's v1.0 consumer parses today's bytes without failing and recovers every v1.0 field.
    SurveillanceRawEvent parsedByOldConsumer = SurveillanceRawEvent.parseFrom(todaysEventBytes);
    PositionReport recovered = SurveillanceEventMapper.toDomain(parsedByOldConsumer);

    assertThat(recovered).isEqualTo(baseReport);
    assertThat(parsedByOldConsumer.getSchemaVersion()).isEqualTo("1.1");
    // Protobuf preserves unknown fields in UnknownFieldSet rather than throwing or corrupting.
    assertThat(parsedByOldConsumer.getUnknownFields().hasField(15)).isTrue();
    assertThat(parsedByOldConsumer.getUnknownFields().hasField(16)).isTrue();
  }

  @Test
  @DisplayName("Optional aviation fields stay absent (not zero) when omitted by an older producer")
  void optionalAviationFieldsRemainAbsentWhenOmitted() throws Exception {
    PositionReport minimalReport =
        new PositionReport(
            Icao24.of("458802"),
            Instant.parse("2026-12-30T08:20:00Z"),
            Instant.parse("2026-12-30T08:20:00.200Z"),
            SurveillanceSource.live("opensky-dk"),
            new Wgs84Position(55.5856, 12.1314),
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            ReportQuality.unknown(true));

    byte[] bytes = SurveillanceEventMapper.toProto(minimalReport).toByteArray();
    SurveillanceRawEvent decoded = SurveillanceRawEvent.parseFrom(bytes);
    PositionReport roundTripped = SurveillanceEventMapper.toDomain(decoded);

    assertThat(decoded.hasPressureAltitudeFt()).isFalse();
    assertThat(decoded.hasGeometricAltitudeFt()).isFalse();
    assertThat(decoded.hasCallsign()).isFalse();
    assertThat(decoded.hasSquawk()).isFalse();
    assertThat(decoded.hasGroundSpeedKt()).isFalse();
    assertThat(decoded.hasTrueTrackDeg()).isFalse();
    assertThat(decoded.getQuality().hasNic()).isFalse();
    assertThat(decoded.getQuality().hasNacP()).isFalse();
    assertThat(decoded.getQuality().hasSil()).isFalse();
    assertThat(decoded.getQuality().getOnGround()).isTrue();
    assertThat(roundTripped).isEqualTo(minimalReport);
  }
}
