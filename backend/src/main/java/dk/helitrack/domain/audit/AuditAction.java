package dk.helitrack.domain.audit;

/** What somebody did with restricted data ({@code HT-SEC-02}). */
public enum AuditAction {
  /** Looked at it on a page. Counts for some minutes, because pages ask again every second. */
  VIEW,
  /** Took it out of the system, as a file. */
  EXPORT,
  /** Asked for a change. Recorded before it happens. */
  CHANGE,
  /** What came out of a change. */
  RESULT
}
