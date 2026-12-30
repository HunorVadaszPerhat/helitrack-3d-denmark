package dk.helitrack.domain.model;

/**
 * Provenance of a helicopter attitude and rotor-speed sample (Sub-Task 1.4.5, HT-SIM-02, HT-ATT-01).
 *
 * <p>Standard ADS-B carries neither pitch nor rotor speed. Every attitude sample must therefore
 * carry an explicit provenance so operators and downstream displays never mistake synthesized or
 * estimated values for measured flight-data-recorder telemetry.
 */
public enum AttitudeProvenance {
  /** Synthesized by the HeliTrack traffic simulator (never real aircraft sensor data). */
  SIMULATED,
  /** Estimated mathematically from surveillance track kinematics (e.g., bank from turn rate). */
  DERIVED,
  /** Measured directly by an onboard attitude/rotor sensor or flight-data recorder. */
  RECORDED
}
