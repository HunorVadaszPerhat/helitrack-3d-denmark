package dk.helitrack.domain.replay;

import java.util.List;

/**
 * Structural channel-isolation guard enforcing Design Rule 6 ("Live, replay and simulation share
 * code but never a channel. No test or replay can reach an operator's live picture.") (Sub-Task
 * 3.1.1).
 */
public final class ReplayChannelGuard {

  /** Exclusive destination prefix permitted for isolated replay sessions. */
  public static final String REPLAY_DESTINATION_PREFIX = "/topic/replay/";

  /** Known live operational STOMP and Kafka channels that replay must NEVER touch. */
  public static final List<String> FORBIDDEN_LIVE_DESTINATIONS =
      List.of(
          "/topic/live/",
          "/topic/airspace/",
          "/topic/tracks/",
          "/topic/alerts/",
          "surveillance.raw",
          "track.state",
          "alert.event");

  private ReplayChannelGuard() {}

  /** Builds the isolated STOMP destination for a single replay session. */
  public static String sessionDestination(String sessionId) {
    if (sessionId == null || sessionId.isBlank()) {
      throw new IllegalArgumentException("sessionId must not be blank");
    }
    String clean = sessionId.trim();
    if (!clean.matches("[A-Za-z0-9_-]{4,64}")) {
      throw new IllegalArgumentException("Invalid replay sessionId: " + sessionId);
    }
    return REPLAY_DESTINATION_PREFIX + clean;
  }

  /**
   * Asserts that {@code destination} is strictly an isolated replay channel; throws {@link
   * ReplayIsolationViolationException} for any live topic, Kafka topic, or path traversal.
   */
  public static void assertReplayOnlyDestination(String destination) {
    if (destination == null || destination.isBlank()) {
      throw new ReplayIsolationViolationException("Replay destination must not be blank");
    }
    String normalized = destination.trim();
    if (normalized.contains("..")) {
      throw new ReplayIsolationViolationException(
          "Path traversal forbidden in replay destination: " + destination);
    }
    for (String forbidden : FORBIDDEN_LIVE_DESTINATIONS) {
      if (normalized.equals(forbidden) || normalized.startsWith(forbidden)) {
        throw new ReplayIsolationViolationException(
            "Replay data blocked from live destination: " + destination);
      }
    }
    if (!normalized.startsWith(REPLAY_DESTINATION_PREFIX)
        || normalized.length() <= REPLAY_DESTINATION_PREFIX.length()) {
      throw new ReplayIsolationViolationException(
          "Replay destination must start with '"
              + REPLAY_DESTINATION_PREFIX
              + "' and include a session ID: "
              + destination);
    }
  }
}
