package dk.helitrack.application.live;

import dk.helitrack.domain.release.ReleaseLabel;
import java.time.Instant;
import java.util.List;

/**
 * Wire DTO records for the STOMP snapshot-and-delta live picture protocol (Sub-Task 2.3.1,
 * ADR-0008).
 */
public final class LiveTrackMessages {

  private LiveTrackMessages() {}

  public enum DeltaType {
    UPSERT,
    REMOVE
  }

  public record LiveTrackItem(
      String trackKey,
      String icao24,
      String sourceId,
      String provenance,
      String callsign,
      double latitude,
      double longitude,
      Double pressureAltitudeFeet,
      Double geometricAltitudeFeet,
      Double groundSpeedKnots,
      Double trueTrackDegrees,
      Instant timeOfApplicability,
      Instant timeOfReceipt,
      ReleaseLabel label) {}

  /** Full point-in-time picture for one region at exact monotonic sequence {@code sequence}. */
  public record LiveTrackSnapshot(
      String region, long sequence, Instant generatedAt, List<LiveTrackItem> tracks) {}

  /** Numbered incremental change for one region ({@code UPSERT} or {@code REMOVE}). */
  public record LiveTrackDelta(
      String region,
      long sequence,
      DeltaType type,
      String trackKey,
      LiveTrackItem track,
      Instant emittedAt) {}

  public enum ResumeMode {
    DELTAS,
    SNAPSHOT
  }

  /**
   * Reconnect recovery response returned by {@code /app/airspace.{region}/resume.{lastSequence}}:
   * either the exact missing {@code DELTAS} when still inside the replay window, or a fresh {@code
   * SNAPSHOT} fallback when the gap exceeded the buffer or the server restarted (HT-LIV-03).
   */
  public record LiveResumeResponse(
      String region,
      ResumeMode mode,
      LiveTrackSnapshot snapshot,
      List<LiveTrackDelta> deltas,
      long currentSequence) {}
}
