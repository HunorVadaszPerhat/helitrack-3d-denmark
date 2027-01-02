package dk.helitrack.application.audit;

/** It cannot be recorded, so it must not happen. */
public final class AuditUnavailableException extends RuntimeException {

  public AuditUnavailableException(String message, Throwable cause) {
    super(message, cause);
  }
}
