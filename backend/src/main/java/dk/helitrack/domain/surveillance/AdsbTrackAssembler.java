package dk.helitrack.domain.surveillance;

import dk.helitrack.domain.model.AltitudeUnit;
import dk.helitrack.domain.model.Callsign;
import dk.helitrack.domain.model.DomainValidationException;
import dk.helitrack.domain.model.GeometricAltitude;
import dk.helitrack.domain.model.GroundSpeed;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.PressureAltitude;
import dk.helitrack.domain.model.ReportQuality;
import dk.helitrack.domain.model.SpeedUnit;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.model.TrueTrack;
import dk.helitrack.domain.model.VerticalRate;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.surveillance.CprDecoder.CprPosition;
import dk.helitrack.domain.surveillance.DecodedAdsbMessage.AirbornePositionMessage;
import dk.helitrack.domain.surveillance.DecodedAdsbMessage.AirborneVelocityMessage;
import dk.helitrack.domain.surveillance.DecodedAdsbMessage.IdentificationMessage;
import dk.helitrack.domain.surveillance.DecodedAdsbMessage.OperationalStatusMessage;
import dk.helitrack.domain.surveillance.DecodedAdsbMessage.UnsupportedTypeCodeMessage;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Joins the separate 1090ES messages of each aircraft into complete {@link PositionReport}s
 * (Sub-Task 3.2.6).
 *
 * <p>An aircraft never broadcasts a full state vector: position, velocity, callsign, and integrity
 * arrive in different squitters, and one position squitter holds only half of a CPR-encoded
 * position. This class remembers the latest of each per ICAO24 address and emits one report for
 * every position message that resolves to a WGS-84 position.
 *
 * <p>A raw frame carries no clock, so the time of applicability is the time the frame was received.
 * Not thread-safe: one instance belongs to one receiver thread.
 */
public final class AdsbTrackAssembler {

  /** Longest gap between an even and an odd frame that may be combined globally (DO-260B). */
  static final Duration MAX_CPR_PAIR_AGE = Duration.ofSeconds(10);

  /** A velocity older than this is left out of the report instead of being shown as current. */
  static final Duration MAX_VELOCITY_AGE = Duration.ofSeconds(10);

  /** After this much silence everything remembered about an aircraft is forgotten. */
  static final Duration MAX_SILENCE = Duration.ofSeconds(60);

  /** Far above real traffic in radio range; stops spoofed addresses from filling the memory. */
  static final int DEFAULT_MAX_AIRCRAFT = 4_096;

  /** A validated report together with its emitter category in OpenSky numbering (8 = rotorcraft). */
  public record AssembledReport(PositionReport report, Integer emitterCategory) {}

  private final SurveillanceSource source;
  private final Map<Icao24, AircraftMemory> memoryByAircraft;

  public AdsbTrackAssembler(SurveillanceSource source) {
    this(source, DEFAULT_MAX_AIRCRAFT);
  }

  AdsbTrackAssembler(SurveillanceSource source, int maxAircraft) {
    this.source = Objects.requireNonNull(source, "source must not be null");
    // Access-ordered map: when full, the aircraft heard least recently is dropped first.
    this.memoryByAircraft =
        new LinkedHashMap<>(64, 0.75f, true) {
          @Override
          protected boolean removeEldestEntry(Map.Entry<Icao24, AircraftMemory> eldest) {
            return size() > maxAircraft;
          }
        };
  }

  /**
   * Takes one decoded message and returns a report if the message completed a position.
   *
   * @throws DomainValidationException if the message holds an out-of-range value ({@code
   *     HT-DOM-01}); what was remembered about the aircraft before stays intact
   */
  public Optional<AssembledReport> accept(DecodedAdsbMessage message, Instant receivedAt) {
    Objects.requireNonNull(message, "message must not be null");
    Objects.requireNonNull(receivedAt, "receivedAt must not be null");

    Icao24 icao24 = Icao24.of(message.icao24());
    AircraftMemory memory = memoryOf(icao24, receivedAt);

    switch (message) {
      case IdentificationMessage id -> memory.rememberIdentity(id);
      case AirborneVelocityMessage velocity -> memory.rememberVelocity(velocity, receivedAt);
      case OperationalStatusMessage status -> memory.rememberStatus(status);
      case AirbornePositionMessage position -> {
        return memory
            .resolvePosition(position, receivedAt)
            .map(fix -> toReport(icao24, memory, position, fix, receivedAt));
      }
      case UnsupportedTypeCodeMessage ignored -> {
        // Valid frame, but it holds nothing that a track needs.
      }
    }
    return Optional.empty();
  }

  /** Number of aircraft currently remembered. */
  public int aircraftCount() {
    return memoryByAircraft.size();
  }

  private AircraftMemory memoryOf(Icao24 icao24, Instant receivedAt) {
    AircraftMemory memory = memoryByAircraft.get(icao24);
    if (memory == null || isOlderThan(memory.lastHeardAt, receivedAt, MAX_SILENCE)) {
      memory = new AircraftMemory();
      memoryByAircraft.put(icao24, memory);
    }
    memory.lastHeardAt = receivedAt;
    return memory;
  }

  private AssembledReport toReport(
      Icao24 icao24,
      AircraftMemory memory,
      AirbornePositionMessage message,
      Wgs84Position position,
      Instant receivedAt) {
    boolean velocityIsCurrent =
        memory.velocityAt != null && !isOlderThan(memory.velocityAt, receivedAt, MAX_VELOCITY_AGE);
    boolean verticalRateIsCurrent =
        memory.verticalRateAt != null
            && !isOlderThan(memory.verticalRateAt, receivedAt, MAX_VELOCITY_AGE);

    PositionReport report =
        new PositionReport(
            icao24,
            receivedAt,
            receivedAt,
            source,
            position,
            pressureAltitude(message),
            geometricAltitude(message),
            memory.callsign,
            null, // The squawk travels in DF5/DF21 replies, which this decoder does not read.
            velocityIsCurrent ? memory.groundSpeed : null,
            velocityIsCurrent ? memory.trueTrack : null,
            verticalRateIsCurrent ? memory.verticalRate : null,
            ReportQuality.of(message.nic(), memory.nacp, memory.sil, false));
    return new AssembledReport(report, memory.emitterCategory);
  }

  private static PressureAltitude pressureAltitude(AirbornePositionMessage message) {
    // An all-zero altitude field means "not available" and decodes to -1,300 ft, below the valid
    // range. The position is still good, so only the altitude is left out.
    if (!message.barometricAltitude() || message.altitudeFeet() < PressureAltitude.MIN_FEET) {
      return null;
    }
    return PressureAltitude.of(message.altitudeFeet(), AltitudeUnit.FEET);
  }

  private static GeometricAltitude geometricAltitude(AirbornePositionMessage message) {
    // Type codes 20-22 carry height above the WGS-84 ellipsoid; zero means "not available".
    if (message.barometricAltitude() || message.altitudeFeet() == 0) {
      return null;
    }
    return GeometricAltitude.aboveEllipsoid(message.altitudeFeet(), AltitudeUnit.FEET);
  }

  private static boolean isOlderThan(Instant then, Instant now, Duration limit) {
    return Duration.between(then, now).compareTo(limit) > 0;
  }

  /** Latest values heard from one aircraft. */
  private static final class AircraftMemory {
    private Instant lastHeardAt;

    private Callsign callsign;
    private Integer emitterCategory;

    private GroundSpeed groundSpeed;
    private TrueTrack trueTrack;
    private Instant velocityAt;
    private VerticalRate verticalRate;
    private Instant verticalRateAt;

    private Integer nacp;
    private Integer sil;

    private AirbornePositionMessage even;
    private Instant evenAt;
    private AirbornePositionMessage odd;
    private Instant oddAt;
    private Wgs84Position lastFix;
    private Instant lastFixAt;

    void rememberIdentity(IdentificationMessage message) {
      if (!message.callsign().isBlank()) {
        callsign = Callsign.of(message.callsign());
      }
      emitterCategory = toOpenSkyCategory(message.typeCode(), message.emitterCategory());
    }

    void rememberVelocity(AirborneVelocityMessage message, Instant receivedAt) {
      if (message.verticalRateFpm() != null) {
        verticalRate = VerticalRate.ofFeetPerMinute(message.verticalRateFpm());
        verticalRateAt = receivedAt;
      }
      if (message.isAirspeedHeading()) {
        return; // Airspeed and heading are not ground speed and track: wind separates them.
      }
      if (Double.isNaN(message.speedKnots())) {
        return; // The aircraft does not know its velocity. The last one stays until it is too old.
      }
      groundSpeed = GroundSpeed.of(message.speedKnots(), SpeedUnit.KNOTS);
      // A helicopter in a hover has no direction of motion, so it has no track either.
      trueTrack =
          message.speedKnots() > 0.0 ? TrueTrack.ofDegrees(message.trackOrHeadingDeg()) : null;
      velocityAt = receivedAt;
    }

    void rememberStatus(OperationalStatusMessage message) {
      // ADS-B version 0 uses these bits for something else, and NACp 12-15 are reserved.
      boolean qualityDefined = message.adsbVersion() >= 1;
      nacp = qualityDefined && message.nacp() <= ReportQuality.MAX_NACP ? message.nacp() : null;
      sil = qualityDefined ? message.sil() : null;
    }

    /**
     * Resolves a CPR position. A fresh even/odd pair is always preferred because it is unambiguous
     * and so corrects any earlier error; the last fix serves as reference only when no pair exists.
     */
    Optional<Wgs84Position> resolvePosition(AirbornePositionMessage message, Instant receivedAt) {
      if (message.oddFlag()) {
        odd = message;
        oddAt = receivedAt;
      } else {
        even = message;
        evenAt = receivedAt;
      }

      Optional<CprPosition> resolved = Optional.empty();
      if (even != null
          && odd != null
          && Duration.between(evenAt, oddAt).abs().compareTo(MAX_CPR_PAIR_AGE) <= 0) {
        resolved =
            CprDecoder.decodeGlobal(
                even.cprLatRaw(),
                even.cprLonRaw(),
                odd.cprLatRaw(),
                odd.cprLonRaw(),
                message.oddFlag());
      }
      if (resolved.isEmpty()
          && lastFix != null
          && !isOlderThan(lastFixAt, receivedAt, MAX_SILENCE)) {
        resolved =
            Optional.of(
                CprDecoder.decodeLocal(
                    message.cprLatRaw(),
                    message.cprLonRaw(),
                    message.oddFlag(),
                    lastFix.latitudeDegrees(),
                    lastFix.longitudeDegrees()));
      }
      if (resolved.isEmpty()) {
        return Optional.empty();
      }
      Wgs84Position fix =
          Wgs84Position.of(resolved.get().latitudeDeg(), resolved.get().longitudeDeg());
      lastFix = fix;
      lastFixAt = receivedAt;
      return Optional.of(fix);
    }

    /**
     * Translates the broadcast category to OpenSky numbering, which {@code HelicopterClassifier}
     * already understands: set A (type code 4) becomes 1-8, set B (type code 3) 9-15. Sets C and D
     * hold surface vehicles and reserved values and become 0, "no information".
     */
    private static int toOpenSkyCategory(int typeCode, int category) {
      return switch (typeCode) {
        case 4 -> category + 1;
        case 3 -> category == 0 ? 1 : category + 8;
        default -> 0;
      };
    }
  }
}
