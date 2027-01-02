package dk.helitrack.adapter.in.security;

/** What somebody may do. Each endpoint needs one of these, see {@link AccessRules}. */
public enum Permission {
  /** The air picture of this moment, with flights, alarms and search areas. */
  SEE_PICTURE,
  /** What people have decided and done before, with their names. */
  SEE_RECORDS,
  /** If the sources of the picture work. */
  SEE_FEEDS,
  /** Work on alarms, flights, searches and identities, and write into the log. */
  HANDLE_TRAFFIC,
  /** Switch an alarm off for an aircraft, or an airspace on or off, for some time. */
  APPROVE_EXCEPTIONS,
  /** Diagnosis of the system, and its reference data. */
  RUN_SYSTEM
}
