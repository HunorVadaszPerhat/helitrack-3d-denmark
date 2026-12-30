package dk.helitrack.domain.replay;

import java.time.Instant;
import java.util.Objects;

/**
 * Timestamped investigator note attached to a replay case, optionally linked to a bookmark
 * (Sub-Task 3.1.4).
 */
public record InvestigationNote(
    String id,
    Instant timestamp,
    String author,
    String text,
    String linkedBookmarkId) {

  public InvestigationNote {
    if (id == null || id.isBlank()) {
      throw new IllegalArgumentException("id must not be blank");
    }
    Objects.requireNonNull(timestamp, "timestamp must not be null");
    if (author == null || author.isBlank()) {
      throw new IllegalArgumentException("author must not be blank");
    }
    if (text == null || text.isBlank()) {
      throw new IllegalArgumentException("text must not be blank");
    }
  }
}
