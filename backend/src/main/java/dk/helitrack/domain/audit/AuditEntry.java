package dk.helitrack.domain.audit;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * Who did what, and when ({@code HT-SEC-02}).
 *
 * @param at in microseconds
 * @param action the name of an {@link AuditAction}. As text, because a record that somebody has
 *     changed can have anything here
 * @param target the address, for example {@code GET /api/v1/tracks}
 * @param detail what was sent, or what came out. Can be empty
 */
public record AuditEntry(Instant at, Actor actor, String action, String target, String detail) {

  /** Longer texts are cut, and say so. */
  public static final int MAX_TEXT = 16_000;

  private static final String CUT = " [cut]";

  public AuditEntry {
    Objects.requireNonNull(at, "at must not be null");
    Objects.requireNonNull(actor, "actor must not be null");
    Objects.requireNonNull(action, "action must not be null");
    Objects.requireNonNull(target, "target must not be null");
    Objects.requireNonNull(detail, "detail must not be null");
  }

  /**
   * A new entry, with everything as a database can store it and give it back. Otherwise a strange
   * character would look like a manipulation later. What is read back must not go through here: it
   * would repair what somebody has changed.
   */
  public static AuditEntry now(
      Instant at, Actor actor, AuditAction action, String target, String detail) {
    return new AuditEntry(
        at.truncatedTo(ChronoUnit.MICROS),
        new Actor(storable(actor.userName()), storable(actor.role())),
        action.name(),
        storable(target),
        storable(detail));
  }

  private static String storable(String text) {
    String shorter =
        text.length() <= MAX_TEXT ? text : text.substring(0, MAX_TEXT - CUT.length()) + CUT;
    // Half a character becomes a question mark.
    return new String(shorter.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8)
        .replaceAll("\\p{Cntrl}", " ");
  }
}
