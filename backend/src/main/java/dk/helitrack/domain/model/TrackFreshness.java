package dk.helitrack.domain.model;

/** Freshness classification of a track's latest accepted position relative to an evaluation time. */
public enum TrackFreshness {
  /** Latest accepted position is within the configured staleness threshold. */
  FRESH,

  /** Latest accepted position is strictly older than the configured staleness threshold. */
  STALE
}
