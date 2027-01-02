package dk.helitrack.domain.offshore;

import java.time.Instant;
import java.util.UUID;

/**
 * What an operator has written into the log (Sub-Task 3.5.6).
 *
 * @param flightId null if it is not about one flight
 */
public record ShiftNote(UUID flightId, String text, String writtenBy, Instant writtenAt) {

  public static final int MAX_LENGTH = 500;

  public ShiftNote {
    text = Handover.clean(text);
    writtenBy = Handover.operator(writtenBy, "operator");
    FlightPlan.check(
        !text.isEmpty() && text.length() <= MAX_LENGTH,
        "The note is missing or longer than " + MAX_LENGTH + " characters");
    if (writtenAt == null) {
      throw new IllegalArgumentException("writtenAt is required");
    }
  }
}
