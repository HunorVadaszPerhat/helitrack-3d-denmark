package dk.helitrack.domain.model;

import java.time.Duration;
import java.time.Instant;

/**
 * Validated helicopter attitude and rotor-speed sample (Sub-Task 1.4.5, HT-SIM-02).
 *
 * <p>Uses the aerospace North-East-Down (NED) body-axis sign convention:
 *
 * <ul>
 *   <li>{@code pitchDegrees} in {@code [-90, +90]}: positive raises the nose ({@code +10°} = nose
 *       up).
 *   <li>{@code rollDegrees} in {@code [-180, +180]}: positive lowers the right side ({@code +20°} =
 *       right bank).
 *   <li>{@code yawDegrees} in {@code [0, 360)}: nose heading True ({@code 090°} points east).
 *   <li>{@code mainRotorSpeedPercent} and {@code tailRotorSpeedPercent} in {@code [0, 130]}:
 *       percentage of nominal rotor speed ({@code 100%} = nominal flight RPM, {@code 0%} = stopped).
 * </ul>
 *
 * <p>Every sample MUST carry a non-null {@link AttitudeProvenance}. If the {@link
 * SurveillanceSource} has {@link DataProvenance#SIMULATED}, {@code provenance} MUST be {@link
 * AttitudeProvenance#SIMULATED} so simulated attitude can never be disguised as recorded or derived.
 */
public record AttitudeSample(
    Icao24 icao24,
    Instant timeOfApplicability,
    Instant timeOfReceipt,
    SurveillanceSource source,
    AttitudeProvenance provenance,
    double pitchDegrees,
    double rollDegrees,
    double yawDegrees,
    double mainRotorSpeedPercent,
    double tailRotorSpeedPercent) {

  public static final double MIN_PITCH_DEGREES = -90.0;
  public static final double MAX_PITCH_DEGREES = 90.0;
  public static final double MIN_ROLL_DEGREES = -180.0;
  public static final double MAX_ROLL_DEGREES = 180.0;
  public static final double MIN_ROTOR_SPEED_PERCENT = 0.0;
  public static final double MAX_ROTOR_SPEED_PERCENT = 130.0;
  public static final Duration MAX_FUTURE_SKEW = Duration.ofSeconds(5);

  public AttitudeSample {
    if (icao24 == null) {
      throw new DomainValidationException(
          RejectionCause.INVALID_ICAO24, "AttitudeSample icao24 must not be null");
    }
    if (timeOfApplicability == null || timeOfReceipt == null) {
      throw new DomainValidationException(
          RejectionCause.INVALID_TIMESTAMP,
          "AttitudeSample requires both timeOfApplicability and timeOfReceipt");
    }
    if (timeOfApplicability.isAfter(timeOfReceipt.plus(MAX_FUTURE_SKEW))) {
      throw new DomainValidationException(
          RejectionCause.INVALID_TIMESTAMP,
          "AttitudeSample timeOfApplicability ("
              + timeOfApplicability
              + ") exceeds timeOfReceipt ("
              + timeOfReceipt
              + ") by more than "
              + MAX_FUTURE_SKEW);
    }
    if (source == null) {
      throw new DomainValidationException(
          RejectionCause.INVALID_SOURCE, "AttitudeSample source must not be null");
    }
    if (provenance == null) {
      throw new DomainValidationException(
          RejectionCause.MISSING_PROVENANCE,
          "AttitudeSample must declare a non-null provenance (SIMULATED, DERIVED, or RECORDED)");
    }
    if (source.provenance() == DataProvenance.SIMULATED
        && provenance != AttitudeProvenance.SIMULATED) {
      throw new DomainValidationException(
          RejectionCause.MISSING_PROVENANCE,
          "Simulated surveillance source '"
              + source.sourceId()
              + "' must tag attitude provenance as SIMULATED, got: "
              + provenance);
    }
    requireInRange(pitchDegrees, MIN_PITCH_DEGREES, MAX_PITCH_DEGREES, "pitchDegrees");
    requireInRange(rollDegrees, MIN_ROLL_DEGREES, MAX_ROLL_DEGREES, "rollDegrees");
    if (!Double.isFinite(yawDegrees)) {
      throw new DomainValidationException(
          RejectionCause.INVALID_ATTITUDE, "yawDegrees must be finite: " + yawDegrees);
    }
    double normalizedYaw = yawDegrees % 360.0;
    if (normalizedYaw < 0.0) {
      normalizedYaw += 360.0;
    }
    yawDegrees = normalizedYaw == 360.0 ? 0.0 : normalizedYaw;
    requireInRange(
        mainRotorSpeedPercent,
        MIN_ROTOR_SPEED_PERCENT,
        MAX_ROTOR_SPEED_PERCENT,
        "mainRotorSpeedPercent");
    requireInRange(
        tailRotorSpeedPercent,
        MIN_ROTOR_SPEED_PERCENT,
        MAX_ROTOR_SPEED_PERCENT,
        "tailRotorSpeedPercent");
  }

  public boolean isSimulated() {
    return provenance == AttitudeProvenance.SIMULATED;
  }

  private static void requireInRange(double value, double min, double max, String field) {
    if (!Double.isFinite(value) || value < min || value > max) {
      throw new DomainValidationException(
          RejectionCause.INVALID_ATTITUDE,
          String.format("%s must be finite and within [%.1f, %.1f], got: %s", field, min, max, value));
    }
  }
}
