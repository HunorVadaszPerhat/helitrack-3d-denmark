package dk.helitrack.domain.replay;

import dk.helitrack.domain.release.ReleaseLabel;
import java.time.Instant;
import java.util.Objects;

/**
 * Immutable historical surveillance or alert event persisted for incident replay (Sub-Task 3.1.1;
 * {@code HT-RPL-01}).
 *
 * @param label who may see it, now and in every replay (Sub-Task 3.6.3)
 */
public record RecordedSurveillanceEvent(
    String eventId,
    RecordedEventType type,
    Instant occurredAt,
    String subjectId,
    String payloadJson,
    String originalSource,
    ReleaseLabel label) {

  public RecordedSurveillanceEvent {
    if (eventId == null || eventId.isBlank()) {
      throw new IllegalArgumentException("eventId must not be blank");
    }
    Objects.requireNonNull(type, "type must not be null");
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
    if (subjectId == null || subjectId.isBlank()) {
      throw new IllegalArgumentException("subjectId must not be blank");
    }
    if (payloadJson == null || payloadJson.isBlank()) {
      throw new IllegalArgumentException("payloadJson must not be blank");
    }
    if (originalSource == null || originalSource.isBlank()) {
      throw new IllegalArgumentException("originalSource must not be blank");
    }
    Objects.requireNonNull(label, "label must not be null");
  }
}
