package dk.helitrack.application.traffic;

import java.util.Objects;

/** An identity change that was refused. The identity is as it was before (Sub-Task 3.3.3). */
public final class IdentityException extends RuntimeException {

  private final ApiErrorCode errorCode;

  public IdentityException(ApiErrorCode errorCode, String message, Throwable cause) {
    super(message, cause);
    this.errorCode = Objects.requireNonNull(errorCode, "errorCode must not be null");
  }

  public ApiErrorCode errorCode() {
    return errorCode;
  }
}
