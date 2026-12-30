package dk.helitrack.adapter.in.simulator;

import dk.helitrack.domain.model.AttitudeProvenance;
import dk.helitrack.domain.model.AttitudeSample;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.SurveillanceSource;
import java.time.Instant;
import java.util.Objects;

/**
 * Synthesizes realistic helicopter attitude (pitch, roll, yaw) and rotor speeds (main and tail
 * rotor % of nominal) from simulated kinematic state (Sub-Task 1.4.5, HT-SIM-02).
 *
 * <p>Standard ADS-B transponders transmit neither pitch nor rotor RPM. Every sample emitted by this
 * synthesizer is therefore unconditionally marked {@link AttitudeProvenance#SIMULATED} with a
 * {@code SIMULATED} {@link SurveillanceSource}.
 */
public final class HelicopterAttitudeSynthesizer {

  private static final double STANDARD_GRAVITY_MPS2 = 9.80665;
  private static final double KNOTS_TO_MPS = 1_852.0 / 3_600.0;
  private static final double MAX_BANK_DEGREES = 45.0;
  private static final double HOVER_PITCH_DEGREES = 2.0;
  private static final double CRUISE_PITCH_DEG_PER_KNOT = -0.04;
  private static final double CLIMB_PITCH_DEG_PER_FPM = 0.002;
  private static final double MAX_PITCH_DEGREES = 15.0;
  private static final double NOMINAL_ROTOR_PERCENT = 100.0;

  private final SurveillanceSource simulatedSource;

  public HelicopterAttitudeSynthesizer(String sourceId) {
    this.simulatedSource = SurveillanceSource.simulated(sourceId);
  }

  /**
   * Computes a {@link AttitudeProvenance#SIMULATED} {@link AttitudeSample} from the helicopter's
   * kinematic state at {@code state.time()}.
   */
  public AttitudeSample synthesize(
      Icao24 icao24, HelicopterKinematicState state, Instant receivedAt) {
    Objects.requireNonNull(icao24, "icao24 must not be null");
    Objects.requireNonNull(state, "state must not be null");
    Objects.requireNonNull(receivedAt, "receivedAt must not be null");

    double yawDeg = state.headingDegrees();
    double rollDeg = computeCoordinatedBankDegrees(state);
    double pitchDeg = computeFuselagePitchDegrees(state);
    double mainRotorPct = computeMainRotorSpeedPercent(state);
    // Tail rotor is mechanically geared to the main transmission.
    double tailRotorPct = mainRotorPct;

    return new AttitudeSample(
        icao24,
        state.time(),
        receivedAt,
        simulatedSource,
        AttitudeProvenance.SIMULATED,
        pitchDeg,
        rollDeg,
        yawDeg,
        mainRotorPct,
        tailRotorPct);
  }

  /**
   * Coordinated-turn bank angle: {@code phi = atan(v_TAS * omega / g)}. Positive turn rate (right
   * turn) produces positive roll (right side down). At 120 kt and 3 deg/s (rate-one turn), this
   * yields 18.24 degrees.
   */
  static double computeCoordinatedBankDegrees(HelicopterKinematicState state) {
    if (state.onGround() || state.hovering() || state.trueAirspeedKnots() < 1.0) {
      return 0.0;
    }
    double tasMps = state.trueAirspeedKnots() * KNOTS_TO_MPS;
    double turnRateRadPerSec = Math.toRadians(state.turnRateDegPerSec());
    double bankDeg = Math.toDegrees(Math.atan2(tasMps * turnRateRadPerSec, STANDARD_GRAVITY_MPS2));
    return clamp(bankDeg, -MAX_BANK_DEGREES, MAX_BANK_DEGREES);
  }

  /**
   * Fuselage pitch: level on ground, slight nose-up in hover, nose-down proportional to forward
   * airspeed in cruise (rotor disc tilts forward to produce thrust), adjusted for climb/descent.
   */
  static double computeFuselagePitchDegrees(HelicopterKinematicState state) {
    if (state.onGround()) {
      return 0.0;
    }
    if (state.hovering()) {
      return HOVER_PITCH_DEGREES;
    }
    double forwardPitch = CRUISE_PITCH_DEG_PER_KNOT * state.trueAirspeedKnots();
    double verticalAdjustment = clamp(CLIMB_PITCH_DEG_PER_FPM * state.verticalSpeedFpm(), -3.0, 3.0);
    return clamp(forwardPitch + verticalAdjustment, -MAX_PITCH_DEGREES, MAX_PITCH_DEGREES);
  }

  /** Main rotor speed (% of nominal Nr): 0% when parked on ground, ~100% governed in flight. */
  static double computeMainRotorSpeedPercent(HelicopterKinematicState state) {
    if (state.onGround() && state.trueAirspeedKnots() == 0.0 && state.verticalSpeedFpm() == 0.0) {
      return 0.0;
    }
    // Subtle governor droop under climb load, slight rise in descent.
    double governed = NOMINAL_ROTOR_PERCENT - (0.0002 * state.verticalSpeedFpm());
    return clamp(governed, 98.0, 102.0);
  }

  private static double clamp(double value, double min, double max) {
    return Math.max(min, Math.min(max, value));
  }
}
