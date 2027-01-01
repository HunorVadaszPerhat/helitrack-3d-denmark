package dk.helitrack.domain.model;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Validated surveillance position report carrying both time of applicability (when the aircraft was
 * observed) and time of receipt (when our adapter received the frame), together with source,
 * provenance, unit-safe kinematics, and position quality indicators (Design Rules 2 and 3).
 *
 * <p>Optional surveillance fields ({@code pressureAltitude}, {@code geometricAltitude}, {@code
 * callsign}, {@code squawk}, {@code groundSpeed}, {@code trueTrack}, {@code verticalRate}) may be
 * {@code null} when a partial ADS-B frame or grounded aircraft omits them.
 */
public record PositionReport(
    Icao24 icao24,
    Instant timeOfApplicability,
    Instant timeOfReceipt,
    SurveillanceSource source,
    Wgs84Position position,
    PressureAltitude pressureAltitude,
    GeometricAltitude geometricAltitude,
    Callsign callsign,
    Squawk squawk,
    GroundSpeed groundSpeed,
    TrueTrack trueTrack,
    VerticalRate verticalRate,
    ReportQuality quality) {

  /**
   * Maximum tolerated forward clock skew between a remote sensor's time of applicability and local
   * receipt time. Rejects obviously corrupt future timestamps while tolerating small NTP drift.
   */
  public static final Duration MAX_FUTURE_CLOCK_SKEW = Duration.ofSeconds(5);

  public PositionReport {
    if (icao24 == null) {
      throw new DomainValidationException(
          RejectionCause.INVALID_ICAO24, "PositionReport icao24 must not be null");
    }
    if (timeOfApplicability == null) {
      throw new DomainValidationException(
          RejectionCause.INVALID_TIMESTAMP, "PositionReport timeOfApplicability must not be null");
    }
    if (timeOfReceipt == null) {
      throw new DomainValidationException(
          RejectionCause.INVALID_TIMESTAMP, "PositionReport timeOfReceipt must not be null");
    }
    if (timeOfApplicability.isAfter(timeOfReceipt.plus(MAX_FUTURE_CLOCK_SKEW))) {
      throw new DomainValidationException(
          RejectionCause.INVALID_TIMESTAMP,
          String.format(
              "PositionReport timeOfApplicability (%s) exceeds timeOfReceipt (%s) by more than %s",
              timeOfApplicability, timeOfReceipt, MAX_FUTURE_CLOCK_SKEW));
    }
    if (source == null) {
      throw new DomainValidationException(
          RejectionCause.INVALID_SOURCE, "PositionReport source must not be null");
    }
    if (position == null) {
      throw new DomainValidationException(
          RejectionCause.INVALID_POSITION, "PositionReport position must not be null");
    }
    if (quality == null) {
      throw new DomainValidationException(
          RejectionCause.INVALID_QUALITY, "PositionReport quality must not be null");
    }
  }

  /**
   * Returns ingest transport latency ({@code timeOfReceipt - timeOfApplicability}), clamped to zero
   * if minor clock skew placed applicability slightly ahead of receipt.
   */
  public Duration ingestLatency() {
    Duration delta = Duration.between(timeOfApplicability, timeOfReceipt);
    return delta.isNegative() ? Duration.ZERO : delta;
  }

  /**
   * Returns the age of this report at {@code referenceNow} relative to its time of applicability,
   * clamped to zero if {@code referenceNow} precedes applicability.
   */
  public Duration ageAt(Instant referenceNow) {
    if (referenceNow == null) {
      throw new DomainValidationException(
          RejectionCause.INVALID_TIMESTAMP, "referenceNow must not be null");
    }
    Duration delta = Duration.between(timeOfApplicability, referenceNow);
    return delta.isNegative() ? Duration.ZERO : delta;
  }

  public Optional<PressureAltitude> optionalPressureAltitude() {
    return Optional.ofNullable(pressureAltitude);
  }

  public Optional<GeometricAltitude> optionalGeometricAltitude() {
    return Optional.ofNullable(geometricAltitude);
  }

  public Optional<Callsign> optionalCallsign() {
    return Optional.ofNullable(callsign);
  }

  public Optional<Squawk> optionalSquawk() {
    return Optional.ofNullable(squawk);
  }

  public Optional<GroundSpeed> optionalGroundSpeed() {
    return Optional.ofNullable(groundSpeed);
  }

  public Optional<TrueTrack> optionalTrueTrack() {
    return Optional.ofNullable(trueTrack);
  }

  public Optional<VerticalRate> optionalVerticalRate() {
    return Optional.ofNullable(verticalRate);
  }
}
