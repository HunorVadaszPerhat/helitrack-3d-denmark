package dk.helitrack.adapter.in.security;

/** What somebody may do. Each endpoint needs one of these, see {@link AccessRules}. */
public enum Permission {
  /** The air picture of this moment, with flights, alarms and search areas. */
  SEE_PICTURE,
  /**
   * Also what has the label RESTRICTED (Sub-Task 3.6.3). It opens no endpoint. It decides what an
   * endpoint puts into its answer.
   */
  SEE_RESTRICTED,
  /** What people have decided and done before, with their names. */
  SEE_RECORDS,
  /** Who has seen, changed or exported restricted data, and if the record of it is intact. */
  SEE_AUDIT,
  /** Say afterwards if an emergency access was justified. The only change that an auditor makes. */
  REVIEW_EMERGENCY_ACCESS,
  /** If the sources of the picture work. */
  SEE_FEEDS,
  /** Work on alarms, flights, searches and identities, and write into the log. */
  HANDLE_TRAFFIC,
  /** Switch an alarm off for an aircraft, or an airspace on or off, for some time. */
  APPROVE_EXCEPTIONS,
  /** Work as {@link Role#inEmergency()} for a short time, with a reason and a review. */
  USE_EMERGENCY_ACCESS,
  /** Diagnosis of the system, and its reference data. */
  RUN_SYSTEM
}
