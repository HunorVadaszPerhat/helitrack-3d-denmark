package dk.helitrack.adapter.in.opensky;

/**
 * Operator-visible health state of an external surveillance feed (Sub-Task 1.3.5, HT-ING-02).
 */
public enum FeedHealthState {
  /** Feed is configured/standby and has not attempted a live poll yet. */
  IDLE,
  /** Latest poll succeeded and data is within the freshness threshold. */
  HEALTHY,
  /** One or two consecutive polls failed, below the STALE failure threshold. */
  DEGRADED,
  /**
   * Three or more consecutive polls failed (HT-ING-02), or no successful poll has completed within
   * the configured staleness window (default 90 s).
   */
  STALE
}
