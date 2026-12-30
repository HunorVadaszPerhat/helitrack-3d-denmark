package dk.helitrack.domain.prediction;

/** Kinematic motion model used to extrapolate an aircraft position (Sub-Task 2.7.1). */
public enum MotionModel {
  /** Straight-line geodesic extrapolation at constant ground speed and track. */
  CONSTANT_VELOCITY,
  /** Circular-arc ellipsoidal extrapolation at constant ground speed and turn rate. */
  CONSTANT_TURN_RATE
}
