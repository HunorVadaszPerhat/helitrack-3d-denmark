package dk.helitrack.adapter.in.opensky;

import dk.helitrack.domain.model.AltitudeUnit;
import dk.helitrack.domain.model.Callsign;
import dk.helitrack.domain.model.DomainValidationException;
import dk.helitrack.domain.model.GeometricAltitude;
import dk.helitrack.domain.model.GroundSpeed;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.PressureAltitude;
import dk.helitrack.domain.model.RejectionCause;
import dk.helitrack.domain.model.RejectionCounter;
import dk.helitrack.domain.model.ReportQuality;
import dk.helitrack.domain.model.SpeedUnit;
import dk.helitrack.domain.model.Squawk;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.model.TrueTrack;
import dk.helitrack.domain.model.VerticalRate;
import dk.helitrack.domain.model.Wgs84Position;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Maps OpenSky Network {@code /states/all} positional JSON arrays (17 standard elements or 18
 * extended elements) into validated HeliTrack domain {@link PositionReport} instances (Sub-Task
 * 1.3.2).
 *
 * <p>Per-vector validation failures are isolated so one corrupt transponder frame never discards
 * healthy aircraft in the same poll; every rejection is counted by {@link RejectionCause}
 * (HT-DOM-01), every altitude preserves its explicit unit and datum (HT-DOM-02), and emergency
 * squawks ({@code 7500}, {@code 7600}, {@code 7700}) are flagged immediately (HT-ING-03).
 */
public class OpenSkyStateVectorMapper {

  public static final String METRIC_STATES_ACCEPTED = "helitrack.opensky.states.accepted";
  public static final String METRIC_STATES_REJECTED = "helitrack.opensky.states.rejected";
  public static final String METRIC_EMERGENCY_SQUAWK =
      "helitrack.opensky.states.emergency_squawk";

  // Official OpenSky /states/all zero-based array indices.
  private static final int IDX_ICAO24 = 0;
  private static final int IDX_CALLSIGN = 1;
  private static final int IDX_ORIGIN_COUNTRY = 2;
  private static final int IDX_TIME_POSITION = 3;
  private static final int IDX_LAST_CONTACT = 4;
  private static final int IDX_LONGITUDE = 5;
  private static final int IDX_LATITUDE = 6;
  private static final int IDX_BARO_ALTITUDE = 7;
  private static final int IDX_ON_GROUND = 8;
  private static final int IDX_VELOCITY = 9;
  private static final int IDX_TRUE_TRACK = 10;
  private static final int IDX_VERTICAL_RATE = 11;
  private static final int IDX_GEO_ALTITUDE = 13;
  private static final int IDX_SQUAWK = 14;
  private static final int IDX_SPI = 15;
  private static final int IDX_POSITION_SOURCE = 16;
  private static final int IDX_CATEGORY = 17;
  private static final int MIN_STANDARD_LENGTH = 17;

  private static final Logger log = LoggerFactory.getLogger(OpenSkyStateVectorMapper.class);

  private final SurveillanceSource source;
  private final RejectionCounter rejectionCounter;
  private final MeterRegistry meterRegistry;
  private final Counter acceptedCounter;
  private final Map<RejectionCause, Counter> rejectionMetrics;

  public OpenSkyStateVectorMapper(
      SurveillanceSource source, RejectionCounter rejectionCounter, MeterRegistry meterRegistry) {
    this.source = Objects.requireNonNull(source, "source must not be null");
    this.rejectionCounter =
        Objects.requireNonNull(rejectionCounter, "rejectionCounter must not be null");
    this.meterRegistry = Objects.requireNonNull(meterRegistry, "meterRegistry must not be null");

    this.acceptedCounter =
        Counter.builder(METRIC_STATES_ACCEPTED)
            .description("Total OpenSky state vectors mapped into valid domain PositionReports")
            .register(meterRegistry);

    EnumMap<RejectionCause, Counter> metrics = new EnumMap<>(RejectionCause.class);
    for (RejectionCause cause : RejectionCause.values()) {
      metrics.put(
          cause,
          Counter.builder(METRIC_STATES_REJECTED)
              .description("Total OpenSky state vectors rejected by domain validation cause")
              .tag("cause", cause.name())
              .register(meterRegistry));
    }
    this.rejectionMetrics = metrics;
  }

  /** Maps a decoded OpenSky {@code /states/all} envelope into a typed {@link OpenSkyPollResult}. */
  public OpenSkyPollResult mapEnvelope(
      Long snapshotEpochSeconds,
      List<List<Object>> rawStates,
      Instant receivedAt,
      OptionalInt rateLimitRemaining) {
    Objects.requireNonNull(receivedAt, "receivedAt must not be null");
    if (snapshotEpochSeconds == null || snapshotEpochSeconds <= 0) {
      throw new OpenSkyApiException(
          "OpenSky /states/all payload missing valid snapshot 'time': " + snapshotEpochSeconds);
    }

    Instant snapshotTime = Instant.ofEpochSecond(snapshotEpochSeconds);
    List<OpenSkyStateObservation> observations = new ArrayList<>();
    EnumMap<RejectionCause, Long> batchRejections = new EnumMap<>(RejectionCause.class);

    if (rawStates != null) {
      for (List<Object> rawVector : rawStates) {
        try {
          OpenSkyStateObservation observation = mapSingleVector(rawVector, snapshotTime, receivedAt);
          observations.add(observation);
          acceptedCounter.increment();

          if (observation.hasEmergencySquawk()) {
            String code = observation.report().squawk().code();
            Counter.builder(METRIC_EMERGENCY_SQUAWK)
                .description("Detected ICAO emergency squawk codes (7500/7600/7700) in OpenSky polls")
                .tag("code", code)
                .register(meterRegistry)
                .increment();
            log.warn(
                "Emergency squawk {} detected on aircraft {} (callsign={})",
                code,
                observation.report().icao24().hex(),
                observation.report().optionalCallsign().map(Callsign::value).orElse("<none>"));
          }
        } catch (DomainValidationException ex) {
          RejectionCause cause = ex.rejectionCause();
          rejectionCounter.record(cause);
          rejectionMetrics.get(cause).increment();
          batchRejections.merge(cause, 1L, Long::sum);
          log.debug("Rejected OpenSky state vector [{}]: {}", cause, ex.getMessage());
        }
      }
    }

    return new OpenSkyPollResult(
        snapshotTime, receivedAt, observations, batchRejections, rateLimitRemaining);
  }

  /** Returns the cumulative domain rejection counter shared by this mapper. */
  public RejectionCounter rejectionCounter() {
    return rejectionCounter;
  }

  private OpenSkyStateObservation mapSingleVector(
      List<Object> vector, Instant snapshotTime, Instant receivedAt) {
    if (vector == null || vector.size() < MIN_STANDARD_LENGTH) {
      throw new DomainValidationException(
          RejectionCause.INVALID_POSITION,
          "OpenSky state vector is null or shorter than " + MIN_STANDARD_LENGTH + " elements");
    }

    Icao24 icao24 = Icao24.of(readOptionalString(vector, IDX_ICAO24));
    Callsign callsign = parseOptionalCallsign(readOptionalString(vector, IDX_CALLSIGN));
    String originCountry = readOptionalString(vector, IDX_ORIGIN_COUNTRY);

    Instant timeOfApplicability =
        resolveTimeOfApplicability(
            readOptionalLong(vector, IDX_TIME_POSITION, RejectionCause.INVALID_TIMESTAMP),
            readOptionalLong(vector, IDX_LAST_CONTACT, RejectionCause.INVALID_TIMESTAMP),
            snapshotTime);

    // OpenSky places longitude at index 5 and latitude at index 6; Wgs84Position takes (lat, lon).
    Double longitude = readOptionalDouble(vector, IDX_LONGITUDE, RejectionCause.INVALID_POSITION);
    Double latitude = readOptionalDouble(vector, IDX_LATITUDE, RejectionCause.INVALID_POSITION);
    if (latitude == null || longitude == null) {
      throw new DomainValidationException(
          RejectionCause.INVALID_POSITION,
          "OpenSky state vector for " + icao24.hex() + " has no latitude/longitude");
    }
    Wgs84Position position = Wgs84Position.of(latitude, longitude);

    Double baroMetres =
        readOptionalDouble(vector, IDX_BARO_ALTITUDE, RejectionCause.INVALID_ALTITUDE);
    PressureAltitude pressureAltitude =
        baroMetres != null ? PressureAltitude.of(baroMetres, AltitudeUnit.METRES) : null;

    Double geoMetres =
        readOptionalDouble(vector, IDX_GEO_ALTITUDE, RejectionCause.INVALID_ALTITUDE);
    GeometricAltitude geometricAltitude =
        geoMetres != null
            ? GeometricAltitude.aboveEllipsoid(geoMetres, AltitudeUnit.METRES)
            : null;

    boolean onGround = readBoolean(vector, IDX_ON_GROUND);
    ReportQuality quality = ReportQuality.unknown(onGround);

    Double velocityMs =
        readOptionalDouble(vector, IDX_VELOCITY, RejectionCause.INVALID_GROUND_SPEED);
    GroundSpeed groundSpeed =
        velocityMs != null ? GroundSpeed.of(velocityMs, SpeedUnit.METRES_PER_SECOND) : null;

    Double trueTrackDeg =
        readOptionalDouble(vector, IDX_TRUE_TRACK, RejectionCause.INVALID_TRUE_TRACK);
    TrueTrack trueTrack = trueTrackDeg != null ? TrueTrack.ofDegrees(trueTrackDeg) : null;

    Double verticalRateMs =
        readOptionalDouble(vector, IDX_VERTICAL_RATE, RejectionCause.INVALID_VERTICAL_RATE);
    VerticalRate verticalRate =
        verticalRateMs != null ? VerticalRate.ofMetresPerSecond(verticalRateMs) : null;
    Squawk squawk = parseOptionalSquawk(readOptionalString(vector, IDX_SQUAWK));
    boolean spi = readBoolean(vector, IDX_SPI);
    OpenSkyPositionSource positionSource =
        OpenSkyPositionSource.fromCode(readOptionalInteger(vector, IDX_POSITION_SOURCE));
    Integer emitterCategory =
        vector.size() > IDX_CATEGORY ? readOptionalInteger(vector, IDX_CATEGORY) : null;

    PositionReport report =
        new PositionReport(
            icao24,
            timeOfApplicability,
            receivedAt,
            source,
            position,
            pressureAltitude,
            geometricAltitude,
            callsign,
            squawk,
            groundSpeed,
            trueTrack,
            verticalRate,
            quality);

    return new OpenSkyStateObservation(
        report, originCountry, verticalRateMs, spi, positionSource, emitterCategory);
  }

  private static Callsign parseOptionalCallsign(String raw) {
    if (raw == null) {
      return null;
    }
    String trimmed = raw.trim();
    return trimmed.isEmpty() ? null : Callsign.of(trimmed);
  }

  private static Squawk parseOptionalSquawk(String raw) {
    if (raw == null) {
      return null;
    }
    String trimmed = raw.trim();
    return trimmed.isEmpty() ? null : Squawk.of(trimmed);
  }

  private static Instant resolveTimeOfApplicability(
      Long timePositionEpoch, Long lastContactEpoch, Instant snapshotTime) {
    if (timePositionEpoch != null) {
      if (timePositionEpoch <= 0) {
        throw new DomainValidationException(
            RejectionCause.INVALID_TIMESTAMP,
            "OpenSky time_position must be positive epoch seconds: " + timePositionEpoch);
      }
      return Instant.ofEpochSecond(timePositionEpoch);
    }
    if (lastContactEpoch != null) {
      if (lastContactEpoch <= 0) {
        throw new DomainValidationException(
            RejectionCause.INVALID_TIMESTAMP,
            "OpenSky last_contact must be positive epoch seconds: " + lastContactEpoch);
      }
      return Instant.ofEpochSecond(lastContactEpoch);
    }
    return snapshotTime;
  }

  private static String readOptionalString(List<Object> vector, int index) {
    Object value = vector.get(index);
    if (value == null) {
      return null;
    }
    return value.toString();
  }

  private static Double readOptionalDouble(
      List<Object> vector, int index, RejectionCause failureCause) {
    Object value = vector.get(index);
    if (value == null) {
      return null;
    }
    if (value instanceof Number number) {
      return number.doubleValue();
    }
    if (failureCause != null) {
      throw new DomainValidationException(
          failureCause, "Expected numeric value at index " + index + " but got: " + value);
    }
    return null;
  }

  private static Long readOptionalLong(
      List<Object> vector, int index, RejectionCause failureCause) {
    Object value = vector.get(index);
    if (value == null) {
      return null;
    }
    if (value instanceof Number number) {
      return number.longValue();
    }
    throw new DomainValidationException(
        failureCause, "Expected integer timestamp at index " + index + " but got: " + value);
  }

  private static Integer readOptionalInteger(List<Object> vector, int index) {
    Object value = vector.get(index);
    if (value instanceof Number number) {
      return number.intValue();
    }
    return null;
  }

  private static boolean readBoolean(List<Object> vector, int index) {
    Object value = vector.get(index);
    return value instanceof Boolean bool && bool;
  }
}
