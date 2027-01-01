package dk.helitrack.adapter.out.messaging;

import dk.helitrack.adapter.out.messaging.proto.v1.DataProvenance;
import dk.helitrack.adapter.out.messaging.proto.v1.GeometricAltitudeReference;
import dk.helitrack.adapter.out.messaging.proto.v1.ReportQuality;
import dk.helitrack.adapter.out.messaging.proto.v1.SurveillanceRawEvent;
import dk.helitrack.adapter.out.messaging.proto.v1.SurveillanceSource;
import dk.helitrack.adapter.out.messaging.proto.v1.TrackStateEvent;
import dk.helitrack.adapter.out.messaging.proto.v1.Wgs84Position;
import dk.helitrack.domain.model.AltitudeReference;
import dk.helitrack.domain.model.AltitudeUnit;
import dk.helitrack.domain.model.Callsign;
import dk.helitrack.domain.model.GeometricAltitude;
import dk.helitrack.domain.model.GroundSpeed;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.PressureAltitude;
import dk.helitrack.domain.model.SpeedUnit;
import dk.helitrack.domain.model.Squawk;
import dk.helitrack.domain.model.TrackState;
import dk.helitrack.domain.model.TrueTrack;
import dk.helitrack.domain.model.VerticalRate;
import java.time.Instant;
import java.util.Objects;

/**
 * Lossless mapper between HeliTrack domain value objects and versioned Protobuf v1 Kafka events
 * (Sub-Task 2.1.2, ADR-0006).
 *
 * <p>Preserves time of applicability, time of receipt, vertical height reference, integrity
 * indicators, and provenance (Design Rules 2 and 3). All domain validation invariants are
 * re-enforced on deserialization when constructing domain records.
 */
public final class SurveillanceEventMapper {

  /** Current minor version tag stamped onto every emitted {@code helitrack.events.v1} event. */
  public static final String SCHEMA_VERSION_V1 = "1.0";

  private SurveillanceEventMapper() {}

  /** Converts a validated domain {@link PositionReport} into a {@link SurveillanceRawEvent}. */
  public static SurveillanceRawEvent toProto(PositionReport report) {
    Objects.requireNonNull(report, "report must not be null");

    SurveillanceRawEvent.Builder builder =
        SurveillanceRawEvent.newBuilder()
            .setSchemaVersion(SCHEMA_VERSION_V1)
            .setIcao24(report.icao24().hex())
            .setTimeOfApplicabilityEpochMs(report.timeOfApplicability().toEpochMilli())
            .setTimeOfReceiptEpochMs(report.timeOfReceipt().toEpochMilli())
            .setSource(toProto(report.source()))
            .setPosition(
                Wgs84Position.newBuilder()
                    .setLatitudeDeg(report.position().latitudeDegrees())
                    .setLongitudeDeg(report.position().longitudeDegrees())
                    .build())
            .setQuality(toProto(report.quality()));

    if (report.pressureAltitude() != null) {
      builder.setPressureAltitudeFt(report.pressureAltitude().inFeet());
    }
    if (report.geometricAltitude() != null) {
      builder.setGeometricAltitudeFt(report.geometricAltitude().inFeet());
      builder.setGeometricAltitudeReference(toProto(report.geometricAltitude().reference()));
    }
    if (report.callsign() != null) {
      builder.setCallsign(report.callsign().value());
    }
    if (report.squawk() != null) {
      builder.setSquawk(report.squawk().code());
    }
    if (report.groundSpeed() != null) {
      builder.setGroundSpeedKt(report.groundSpeed().inKnots());
    }
    if (report.trueTrack() != null) {
      builder.setTrueTrackDeg(report.trueTrack().inDegrees());
    }
    if (report.verticalRate() != null) {
      builder.setVerticalRateMps(report.verticalRate().metresPerSecond());
    }

    return builder.build();
  }

  /** Converts a {@link SurveillanceRawEvent} back into a validated domain {@link PositionReport}. */
  public static PositionReport toDomain(SurveillanceRawEvent event) {
    Objects.requireNonNull(event, "event must not be null");

    PressureAltitude pressureAltitude =
        event.hasPressureAltitudeFt()
            ? PressureAltitude.of(event.getPressureAltitudeFt(), AltitudeUnit.FEET)
            : null;

    GeometricAltitude geometricAltitude = null;
    if (event.hasGeometricAltitudeFt()) {
      AltitudeReference reference =
          event.hasGeometricAltitudeReference()
              ? toDomain(event.getGeometricAltitudeReference())
              : AltitudeReference.WGS84_ELLIPSOID;
      geometricAltitude =
          GeometricAltitude.of(event.getGeometricAltitudeFt(), AltitudeUnit.FEET, reference);
    }

    Callsign callsign = event.hasCallsign() ? Callsign.of(event.getCallsign()) : null;
    Squawk squawk = event.hasSquawk() ? Squawk.of(event.getSquawk()) : null;
    GroundSpeed groundSpeed =
        event.hasGroundSpeedKt()
            ? GroundSpeed.of(event.getGroundSpeedKt(), SpeedUnit.KNOTS)
            : null;
    TrueTrack trueTrack =
        event.hasTrueTrackDeg() ? TrueTrack.ofDegrees(event.getTrueTrackDeg()) : null;

    return new PositionReport(
        Icao24.of(event.getIcao24()),
        Instant.ofEpochMilli(event.getTimeOfApplicabilityEpochMs()),
        Instant.ofEpochMilli(event.getTimeOfReceiptEpochMs()),
        toDomain(event.getSource()),
        new dk.helitrack.domain.model.Wgs84Position(
            event.getPosition().getLatitudeDeg(), event.getPosition().getLongitudeDeg()),
        pressureAltitude,
        geometricAltitude,
        callsign,
        squawk,
        groundSpeed,
        trueTrack,
        event.hasVerticalRateMps()
            ? VerticalRate.ofMetresPerSecond(event.getVerticalRateMps())
            : null,
        toDomain(event.getQuality()));
  }

  /** Converts a domain {@link TrackState} into a log-compacted {@link TrackStateEvent}. */
  public static TrackStateEvent toProto(TrackState state, Instant emittedAt) {
    Objects.requireNonNull(state, "state must not be null");
    Objects.requireNonNull(emittedAt, "emittedAt must not be null");

    TrackStateEvent.Builder builder =
        TrackStateEvent.newBuilder()
            .setSchemaVersion(SCHEMA_VERSION_V1)
            .setIcao24(state.icao24().hex())
            .setSource(toProto(state.source()))
            .setLatestReport(toProto(state.latestReport()))
            .setAcceptedCount(state.acceptedCount())
            .setRejectedLateCount(state.rejectedLateCount())
            .setRejectedDuplicateCount(state.rejectedDuplicateCount())
            .setEmittedAtEpochMs(emittedAt.toEpochMilli());

    if (state.lastKnownCallsign() != null) {
      builder.setLastKnownCallsign(state.lastKnownCallsign().value());
    }
    if (state.lastKnownSquawk() != null) {
      builder.setLastKnownSquawk(state.lastKnownSquawk().code());
    }

    return builder.build();
  }

  /** Converts a {@link TrackStateEvent} back into a domain {@link TrackState}. */
  public static TrackState toDomain(TrackStateEvent event) {
    Objects.requireNonNull(event, "event must not be null");

    return new TrackState(
        Icao24.of(event.getIcao24()),
        toDomain(event.getSource()),
        toDomain(event.getLatestReport()),
        event.hasLastKnownCallsign() ? Callsign.of(event.getLastKnownCallsign()) : null,
        event.hasLastKnownSquawk() ? Squawk.of(event.getLastKnownSquawk()) : null,
        event.getAcceptedCount(),
        event.getRejectedLateCount(),
        event.getRejectedDuplicateCount());
  }

  private static SurveillanceSource toProto(dk.helitrack.domain.model.SurveillanceSource source) {
    return SurveillanceSource.newBuilder()
        .setSourceId(source.sourceId())
        .setProvenance(toProto(source.provenance()))
        .build();
  }

  private static dk.helitrack.domain.model.SurveillanceSource toDomain(SurveillanceSource proto) {
    return new dk.helitrack.domain.model.SurveillanceSource(
        proto.getSourceId(), toDomain(proto.getProvenance()));
  }

  private static ReportQuality toProto(dk.helitrack.domain.model.ReportQuality quality) {
    ReportQuality.Builder builder = ReportQuality.newBuilder().setOnGround(quality.onGround());
    if (quality.nic() != null) {
      builder.setNic(quality.nic());
    }
    if (quality.nacP() != null) {
      builder.setNacP(quality.nacP());
    }
    if (quality.sil() != null) {
      builder.setSil(quality.sil());
    }
    return builder.build();
  }

  private static dk.helitrack.domain.model.ReportQuality toDomain(ReportQuality proto) {
    return new dk.helitrack.domain.model.ReportQuality(
        proto.hasNic() ? proto.getNic() : null,
        proto.hasNacP() ? proto.getNacP() : null,
        proto.hasSil() ? proto.getSil() : null,
        proto.getOnGround());
  }

  private static DataProvenance toProto(dk.helitrack.domain.model.DataProvenance provenance) {
    return switch (provenance) {
      case LIVE -> DataProvenance.DATA_PROVENANCE_LIVE;
      case SIMULATED -> DataProvenance.DATA_PROVENANCE_SIMULATED;
      case REPLAY -> DataProvenance.DATA_PROVENANCE_REPLAY;
    };
  }

  private static dk.helitrack.domain.model.DataProvenance toDomain(DataProvenance proto) {
    return switch (proto) {
      case DATA_PROVENANCE_LIVE -> dk.helitrack.domain.model.DataProvenance.LIVE;
      case DATA_PROVENANCE_SIMULATED -> dk.helitrack.domain.model.DataProvenance.SIMULATED;
      case DATA_PROVENANCE_REPLAY -> dk.helitrack.domain.model.DataProvenance.REPLAY;
      case DATA_PROVENANCE_UNSPECIFIED, UNRECOGNIZED ->
          throw new IllegalArgumentException("Unsupported DataProvenance value: " + proto);
    };
  }

  private static GeometricAltitudeReference toProto(AltitudeReference reference) {
    return switch (reference) {
      case WGS84_ELLIPSOID ->
          GeometricAltitudeReference.GEOMETRIC_ALTITUDE_REFERENCE_WGS84_ELLIPSOID;
      case MEAN_SEA_LEVEL ->
          GeometricAltitudeReference.GEOMETRIC_ALTITUDE_REFERENCE_MEAN_SEA_LEVEL;
      case GROUND_LEVEL -> GeometricAltitudeReference.GEOMETRIC_ALTITUDE_REFERENCE_GROUND_LEVEL;
      case STANDARD_PRESSURE_1013_25_HPA ->
          throw new IllegalArgumentException(
              "GeometricAltitude cannot carry STANDARD_PRESSURE_1013_25_HPA");
    };
  }

  private static AltitudeReference toDomain(GeometricAltitudeReference proto) {
    return switch (proto) {
      case GEOMETRIC_ALTITUDE_REFERENCE_WGS84_ELLIPSOID -> AltitudeReference.WGS84_ELLIPSOID;
      case GEOMETRIC_ALTITUDE_REFERENCE_MEAN_SEA_LEVEL -> AltitudeReference.MEAN_SEA_LEVEL;
      case GEOMETRIC_ALTITUDE_REFERENCE_GROUND_LEVEL -> AltitudeReference.GROUND_LEVEL;
      case GEOMETRIC_ALTITUDE_REFERENCE_UNSPECIFIED, UNRECOGNIZED ->
          AltitudeReference.WGS84_ELLIPSOID;
    };
  }
}
