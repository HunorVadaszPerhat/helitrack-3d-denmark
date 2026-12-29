package dk.helitrack.domain.model;

/** Result of applying an incoming {@link PositionReport} to a {@link TrackState} (HT-DOM-03). */
public enum UpdateOutcome {
  /** Report had a strictly newer time of applicability and became the track's latest position. */
  ACCEPTED,

  /** Report was older than the current latest position and was ignored without moving time back. */
  REJECTED_LATE,

  /** Report carried the exact same time of applicability as the current latest position. */
  REJECTED_DUPLICATE,

  /** Report belonged to a different aircraft address or surveillance source than this track. */
  REJECTED_MISMATCHED_KEY
}
