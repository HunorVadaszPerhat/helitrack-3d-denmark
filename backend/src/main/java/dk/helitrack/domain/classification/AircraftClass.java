package dk.helitrack.domain.classification;

/**
 * Classification outcome for an observed aircraft (Sub-Task 1.3.4).
 *
 * <p>Aircraft without sufficient category or type evidence must remain {@link #UNKNOWN} rather than
 * guessing.
 */
public enum AircraftClass {
  HELICOPTER,
  NON_HELICOPTER,
  UNKNOWN
}
