package dk.helitrack.domain.airpicture;

/** Whose side an aircraft is on, as far as we know (Sub-Task 3.3.3). Terms as in APP-6. */
public enum Identity {
  /** One of ours. */
  FRIEND,
  /** Not ours, and no reason for concern: normal civil traffic. */
  NEUTRAL,
  /** Not enough is known. This is where every track starts. */
  UNKNOWN,
  /** Something about it gives reason for concern. */
  SUSPECT
}
