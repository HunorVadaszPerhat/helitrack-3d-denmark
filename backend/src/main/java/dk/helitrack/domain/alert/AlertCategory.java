package dk.helitrack.domain.alert;

/** Operational hazard domain that generated an alert (Sub-Task 2.7.5). */
public enum AlertCategory {
  AIRSPACE,
  OBSTACLE,
  CONFLICT,
  TERRAIN,
  TRACK_LOST,
  /** An offshore flight in an alerting phase (Sub-Task 3.5.3). */
  OFFSHORE
}
