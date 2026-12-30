package dk.helitrack.domain.prediction;

/**
 * Operational surveillance track life-cycle state (Sub-Task 2.7.3).
 */
public enum TrackLifecyclePhase {
  /** Initial detection awaiting confirmation hits (filters single-plot clutter). */
  TENTATIVE,
  /** Established track receiving surveillance reports within the coast threshold. */
  CONFIRMED,
  /** No recent report; position is extrapolated by Kalman prediction with growing uncertainty. */
  COASTING,
  /** Lost track that exceeded the configured coasting window and has been terminated. */
  DROPPED
}
