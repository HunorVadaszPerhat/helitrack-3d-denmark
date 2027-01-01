package dk.helitrack.domain.airpicture;

import java.time.Instant;
import java.util.Objects;

/**
 * Identity of one track, always with the reason for it (Sub-Task 3.3.3).
 *
 * @param operatorId who decided, or null if a rule did
 * @param since when this became the identity; null until the track has been assessed
 */
public record TrackIdentity(
    Identity identity, SetBy setBy, String reason, String operatorId, Instant since) {

  public static final int MAX_REASON_LENGTH = 500;
  public static final int MAX_OPERATOR_LENGTH = 64;

  /** A track that no rule has looked at yet. It is not a change, so it is never recorded. */
  public static final TrackIdentity NOT_ASSESSED =
      new TrackIdentity(Identity.UNKNOWN, SetBy.RULE, "Not assessed yet", null, null);

  public enum SetBy {
    RULE,
    OPERATOR
  }

  public TrackIdentity {
    Objects.requireNonNull(identity, "identity must not be null");
    Objects.requireNonNull(setBy, "setBy must not be null");
    reason = checkText("reason", reason, MAX_REASON_LENGTH);
    if (setBy == SetBy.OPERATOR) {
      operatorId = checkText("operatorId", operatorId, MAX_OPERATOR_LENGTH);
    }
  }

  /**
   * A rule may replace another rule, with two exceptions. What a person decided stays until a person
   * changes it. And a suspicion does not end by itself: an aircraft that set the hijack code and
   * then changes it back may have been told to.
   */
  boolean mayBeReplacedByRule() {
    return setBy == SetBy.RULE && identity != Identity.SUSPECT;
  }

  static String checkText(String name, String text, int maxLength) {
    String trimmed = text == null ? "" : text.strip();
    if (trimmed.isEmpty() || trimmed.length() > maxLength) {
      throw new IllegalArgumentException(name + " must have 1 to " + maxLength + " characters");
    }
    return trimmed;
  }
}
