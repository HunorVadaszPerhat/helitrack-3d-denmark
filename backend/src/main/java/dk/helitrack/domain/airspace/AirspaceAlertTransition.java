package dk.helitrack.domain.airspace;

/** State transitions emitted by {@link AirspaceAlertStateMachine} (Sub-Task 2.5.4). */
public enum AirspaceAlertTransition {
  /** Aircraft entered the horizontal approach buffer at a conflicting altitude. */
  APPROACHING,
  /** Aircraft entered an active airspace volume (immediate, <= 2 s per HT-AIR-01). */
  ENTERED,
  /** Aircraft genuinely departed an airspace volume (cleared hysteresis + dwell time). */
  EXITED,
  /** Aircraft left the approach buffer without entering the volume. */
  CLEARED
}
