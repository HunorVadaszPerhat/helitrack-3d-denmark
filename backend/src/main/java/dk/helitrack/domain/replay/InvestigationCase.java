package dk.helitrack.domain.replay;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Complete saved state of an incident investigation workspace (Sub-Task 3.1.4; {@code HT-RPL-02}).
 *
 * <p>Reopening a saved case must restore every field — replay clock position, speed, mode,
 * selected aircraft, bookmarks, notes, distance measurements, and altitude/speed time series —
 * identically to how it was saved.
 */
public record InvestigationCase(
    String caseId,
    String title,
    String sessionId,
    Instant windowStart,
    Instant windowEnd,
    Instant savedClockTime,
    double savedPlaybackSpeed,
    ReplayMode replayMode,
    String selectedSubjectId,
    List<InvestigationBookmark> bookmarks,
    List<InvestigationNote> notes,
    List<DistanceMeasurement> measurements,
    Map<String, List<TelemetrySample>> telemetryBySubject,
    Instant savedAt) {

  public InvestigationCase {
    if (caseId == null || caseId.isBlank()) {
      throw new IllegalArgumentException("caseId must not be blank");
    }
    if (title == null || title.isBlank()) {
      throw new IllegalArgumentException("title must not be blank");
    }
    if (sessionId == null || sessionId.isBlank()) {
      throw new IllegalArgumentException("sessionId must not be blank");
    }
    Objects.requireNonNull(windowStart, "windowStart must not be null");
    Objects.requireNonNull(windowEnd, "windowEnd must not be null");
    Objects.requireNonNull(savedClockTime, "savedClockTime must not be null");
    if (savedPlaybackSpeed < ReplayClock.MIN_PLAYBACK_SPEED
        || savedPlaybackSpeed > ReplayClock.MAX_PLAYBACK_SPEED) {
      throw new IllegalArgumentException("savedPlaybackSpeed out of range: " + savedPlaybackSpeed);
    }
    Objects.requireNonNull(replayMode, "replayMode must not be null");
    bookmarks = List.copyOf(Objects.requireNonNull(bookmarks, "bookmarks must not be null"));
    notes = List.copyOf(Objects.requireNonNull(notes, "notes must not be null"));
    measurements =
        List.copyOf(Objects.requireNonNull(measurements, "measurements must not be null"));
    Objects.requireNonNull(telemetryBySubject, "telemetryBySubject must not be null");
    Map<String, List<TelemetrySample>> frozenTelemetry = new LinkedHashMap<>();
    for (Map.Entry<String, List<TelemetrySample>> entry : telemetryBySubject.entrySet()) {
      frozenTelemetry.put(entry.getKey(), List.copyOf(entry.getValue()));
    }
    telemetryBySubject = Map.copyOf(frozenTelemetry);
    Objects.requireNonNull(savedAt, "savedAt must not be null");
  }
}
