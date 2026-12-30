package dk.helitrack.domain.replay;

import java.time.Instant;
import java.util.Objects;

/**
 * Envelope published inside an isolated replay session, always tagged {@code replay = true} and
 * bound to a validated {@code /topic/replay/<sessionId>} destination (Sub-Task 3.1.1; {@code
 * HT-RPL-01}, {@code HT-RPL-02}).
 */
public record ReplayEnvelope(
    String sessionId,
    String destination,
    boolean replay,
    Instant replayClock,
    Instant originalOccurredAt,
    long relativeOffsetMillis,
    RecordedSurveillanceEvent event) {

  public ReplayEnvelope {
    if (sessionId == null || sessionId.isBlank()) {
      throw new IllegalArgumentException("sessionId must not be blank");
    }
    ReplayChannelGuard.assertReplayOnlyDestination(destination);
    if (!replay) {
      throw new ReplayIsolationViolationException(
          "ReplayEnvelope must always have replay=true (HT-RPL-02)");
    }
    Objects.requireNonNull(replayClock, "replayClock must not be null");
    Objects.requireNonNull(originalOccurredAt, "originalOccurredAt must not be null");
    if (relativeOffsetMillis < 0) {
      throw new IllegalArgumentException("relativeOffsetMillis must be >= 0");
    }
    Objects.requireNonNull(event, "event must not be null");
  }
}
