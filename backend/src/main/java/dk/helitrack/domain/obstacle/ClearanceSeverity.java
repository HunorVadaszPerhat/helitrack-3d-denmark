package dk.helitrack.domain.obstacle;

/** Alert severity for 3D helicopter-to-turbine obstacle clearance (Sub-Task 2.6.3; {@code HT-OBS-01}). */
public enum ClearanceSeverity {
  /** Outside the configured horizontal or vertical clearance margin. */
  CLEAR,
  /** Inside both the configured horizontal and vertical clearance margins. */
  CAUTION,
  /** Inside half of the configured horizontal and vertical margins (or inside the rotor envelope). */
  WARNING
}
