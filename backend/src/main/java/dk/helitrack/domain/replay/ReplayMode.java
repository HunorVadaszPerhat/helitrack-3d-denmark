package dk.helitrack.domain.replay;

/**
 * Selects whether a replay displays the historical alerts exactly as the operator saw them or
 * recomputes alerts by running current rules over the recorded surveillance stream (Sub-Task
 * 3.1.3).
 */
public enum ReplayMode {
  /** Historical alerts recorded at the time of the original operation. */
  AS_SEEN,
  /** Alerts freshly computed by running current rules/thresholds over recorded positions. */
  AS_RECOMPUTED
}
