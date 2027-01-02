package dk.helitrack.application.emergency;

import dk.helitrack.application.traffic.ApiErrorCode;
import java.util.Objects;

/** A step that was refused (Sub-Task 3.6.5). */
public final class EmergencyAccessException extends RuntimeException {

  private final ApiErrorCode errorCode;

  public EmergencyAccessException(ApiErrorCode errorCode, String message, Throwable cause) {
    super(message, cause);
    this.errorCode = Objects.requireNonNull(errorCode, "errorCode must not be null");
  }

  public ApiErrorCode errorCode() {
    return errorCode;
  }
}
