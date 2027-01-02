package dk.helitrack.domain.emergency;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * Somebody works in the role above their own for a short time (Sub-Task 3.6.5).
 *
 * @param number in the order in which they were started
 * @param role the normal one of this user
 * @param workingAs the one for this time
 * @param reason in the words of the user
 * @param endsAt at this moment it is over already
 * @param endedAt null if the user has not ended it before that
 * @param review null if nobody has reviewed it yet
 */
public record EmergencyAccess(
    long number,
    String userName,
    String role,
    String workingAs,
    String reason,
    Instant startedAt,
    Instant endsAt,
    Instant endedAt,
    Review review) {

  /** Long enough to hand over to somebody who has the role. */
  public static final Duration MAX_DURATION = Duration.ofMinutes(60);

  /** Shorter ones, such as "test", say nothing to the one who reviews it. */
  public static final int MIN_TEXT = 10;

  public static final int MAX_TEXT = 500;

  /** What somebody else thinks about it afterwards. */
  public record Review(Instant at, String by, boolean justified, String comment) {
    public Review {
      Objects.requireNonNull(at, "at must not be null");
      Objects.requireNonNull(by, "by must not be null");
      comment = text(comment, "The comment");
    }
  }

  public EmergencyAccess {
    Objects.requireNonNull(userName, "userName must not be null");
    Objects.requireNonNull(role, "role must not be null");
    Objects.requireNonNull(workingAs, "workingAs must not be null");
    Objects.requireNonNull(startedAt, "startedAt must not be null");
    Objects.requireNonNull(endsAt, "endsAt must not be null");
    reason = text(reason, "The reason");
    Duration duration = Duration.between(startedAt, endsAt);
    if (!duration.isPositive() || duration.compareTo(MAX_DURATION) > 0) {
      throw new IllegalArgumentException(
          "The time must be from 1 to %d minutes".formatted(MAX_DURATION.toMinutes()));
    }
  }

  /** From now on. It gets its number when it is recorded. */
  public static EmergencyAccess start(
      String userName, String role, String workingAs, String reason, int minutes, Instant now) {
    // As exact as the database, so that it is the same after a restart.
    Instant start = now.truncatedTo(ChronoUnit.MICROS);
    return new EmergencyAccess(
        0,
        userName,
        role,
        workingAs,
        reason,
        start,
        start.plus(Duration.ofMinutes(minutes)),
        null,
        null);
  }

  public boolean isActive(Instant now) {
    return endedAt == null && now.isBefore(endsAt);
  }

  /** When it was or will be over. */
  public Instant over() {
    return endedAt == null ? endsAt : endedAt;
  }

  private static String text(String text, String name) {
    String stripped = text == null ? "" : text.strip();
    if (stripped.length() < MIN_TEXT || stripped.length() > MAX_TEXT) {
      throw new IllegalArgumentException(
          "%s must have from %d to %d characters".formatted(name, MIN_TEXT, MAX_TEXT));
    }
    return stripped;
  }
}
