package dk.helitrack.domain.replay;

import java.time.Instant;
import java.util.Objects;

/**
 * Timestamped bookmark placed by an investigator on a replay timeline (Sub-Task 3.1.4).
 */
public record InvestigationBookmark(
    String id,
    Instant timestamp,
    String label,
    String subjectId,
    String category) {

  public InvestigationBookmark {
    if (id == null || id.isBlank()) {
      throw new IllegalArgumentException("id must not be blank");
    }
    Objects.requireNonNull(timestamp, "timestamp must not be null");
    if (label == null || label.isBlank()) {
      throw new IllegalArgumentException("label must not be blank");
    }
    if (subjectId == null || subjectId.isBlank()) {
      throw new IllegalArgumentException("subjectId must not be blank");
    }
    if (category == null || category.isBlank()) {
      throw new IllegalArgumentException("category must not be blank");
    }
  }
}
