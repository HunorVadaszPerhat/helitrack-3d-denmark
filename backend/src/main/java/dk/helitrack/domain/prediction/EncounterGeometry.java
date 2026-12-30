package dk.helitrack.domain.prediction;

/** Relative horizontal encounter geometry between a pair of aircraft (Sub-Task 2.7.4). */
public enum EncounterGeometry {
  /** Opposite tracks closing toward each other (track angle difference >= 150 deg). */
  HEAD_ON,
  /** Converging tracks at an oblique or perpendicular angle (30 deg < angle < 150 deg). */
  CROSSING,
  /** Same-direction tracks with the trailing aircraft closing on the leader (angle <= 30 deg). */
  OVERTAKING,
  /** Tracks moving apart (positive range rate) with separation increasing over time. */
  DIVERGING
}
