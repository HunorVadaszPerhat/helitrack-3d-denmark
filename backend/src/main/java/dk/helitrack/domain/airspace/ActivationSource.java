package dk.helitrack.domain.airspace;

/** Origin of a temporary airspace activation window (Sub-Task 2.5.6). */
public enum ActivationSource {
  /** Entered manually by an airspace monitor or flight follower. */
  MANUAL,
  /** Parsed automatically from an ICAO NOTAM Q-line and B)/C) validity window. */
  NOTAM
}
