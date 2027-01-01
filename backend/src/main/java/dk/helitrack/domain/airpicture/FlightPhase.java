package dk.helitrack.domain.airpicture;

/** The motion models that run side by side in {@link FusionFilter} (Sub-Task 3.3.2). */
public enum FlightPhase {
  /** Straight flight at a steady speed. */
  CRUISE,
  /** Turning or changing speed. */
  TURN,
  /** Standing still, give or take a walking pace. */
  HOVER
}
