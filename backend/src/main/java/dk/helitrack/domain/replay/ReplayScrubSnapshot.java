package dk.helitrack.domain.replay;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Reconstructed air picture snapshot returned when an investigator scrubs a {@link
 * dk.helitrack.application.replay.ReplaySession} to any timestamp (Sub-Task 3.1.2; {@code
 * HT-RPL-02}).
 */
public record ReplayScrubSnapshot(
    String sessionId,
    Instant clockTime,
    int cursorIndex,
    Map<String, RecordedSurveillanceEvent> latestPositionBySubject,
    List<RecordedSurveillanceEvent> alertsUpToTime,
    Optional<Instant> nextAlertAt,
    boolean replay) {

  public ReplayScrubSnapshot {
    if (sessionId == null || sessionId.isBlank()) {
      throw new IllegalArgumentException("sessionId must not be blank");
    }
    Objects.requireNonNull(clockTime, "clockTime must not be null");
    latestPositionBySubject =
        Map.copyOf(Objects.requireNonNull(latestPositionBySubject, "latestPositionBySubject must not be null"));
    alertsUpToTime =
        List.copyOf(Objects.requireNonNull(alertsUpToTime, "alertsUpToTime must not be null"));
    Objects.requireNonNull(nextAlertAt, "nextAlertAt must not be null");
    if (!replay) {
      throw new ReplayIsolationViolationException(
          "ReplayScrubSnapshot must always have replay=true (HT-RPL-02)");
    }
  }
}
