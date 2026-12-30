package dk.helitrack.domain.replay;

/**
 * Thrown whenever replay data is directed toward any non-replay or live operational destination
 * (Sub-Task 3.1.1; Design Rule 6).
 */
public final class ReplayIsolationViolationException extends SecurityException {

  public ReplayIsolationViolationException(String message) {
    super(message);
  }
}
