package dk.helitrack.domain.audit;

import java.time.Instant;
import java.util.Objects;

/**
 * Where the chain ended at some time. It is kept outside of the database (Sub-Task 3.6.4), because
 * the chain alone cannot tell if somebody has cut off its end, or has calculated all of it again.
 */
public record AuditCheckpoint(ChainPosition position, Instant at) {

  public AuditCheckpoint {
    Objects.requireNonNull(position, "position must not be null");
    Objects.requireNonNull(at, "at must not be null");
  }
}
