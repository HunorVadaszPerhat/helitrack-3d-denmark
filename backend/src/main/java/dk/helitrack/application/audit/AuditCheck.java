package dk.helitrack.application.audit;

import dk.helitrack.domain.audit.AuditCheckpoint;
import java.time.Instant;
import java.util.List;

/**
 * The result of looking at every record ({@code HT-SEC-03}).
 *
 * @param waiting records that are not in the database yet
 * @param newestCheckpoint null if there is none
 * @param problems empty if nothing was changed
 */
public record AuditCheck(
    Instant at, long records, int waiting, AuditCheckpoint newestCheckpoint, List<String> problems) {

  public boolean intact() {
    return problems.isEmpty();
  }
}
