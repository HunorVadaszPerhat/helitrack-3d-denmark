package dk.helitrack.application.audit;

import dk.helitrack.domain.audit.AuditRecord;
import dk.helitrack.domain.audit.ChainPosition;
import java.util.List;
import java.util.Optional;

/** The records in the database. There is no way to change or delete one. */
public interface AuditStore {

  /** Adds the record. Doing it twice is the same as once. */
  void append(AuditRecord record);

  /** Empty before the first record. */
  Optional<ChainPosition> last();

  /** The next ones after this number, oldest first. */
  List<AuditRecord> after(long sequence, int limit);

  /**
   * Newest first.
   *
   * @param userName null for all users
   * @param role as it is in the records, null for all
   */
  List<AuditRecord> before(long sequence, String userName, String role, int limit);
}
