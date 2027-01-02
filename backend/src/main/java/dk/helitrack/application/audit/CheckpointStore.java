package dk.helitrack.application.audit;

import dk.helitrack.domain.audit.AuditCheckpoint;
import java.util.List;

/** Signed checkpoints, outside of the database. */
public interface CheckpointStore {

  /**
   * @param genuine with a valid signature, oldest first
   * @param problems what else was found
   */
  record Checkpoints(List<AuditCheckpoint> genuine, List<String> problems) {}

  void append(AuditCheckpoint checkpoint);

  Checkpoints read();
}
