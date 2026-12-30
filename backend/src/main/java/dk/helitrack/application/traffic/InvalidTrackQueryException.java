package dk.helitrack.application.traffic;

import java.util.Objects;

/**
 * Exception raised when a traffic query violates input validation rules, mapped to an RFC 9457
 * Problem Details response with a stable {@link ApiErrorCode} (Sub-Task 1.5.1, HT-HMI-03).
 */
public final class InvalidTrackQueryException extends RuntimeException {

  private final ApiErrorCode errorCode;

  public InvalidTrackQueryException(ApiErrorCode errorCode, String detail) {
    super(Objects.requireNonNull(detail, "detail must not be null"));
    this.errorCode = Objects.requireNonNull(errorCode, "errorCode must not be null");
  }

  public ApiErrorCode errorCode() {
    return errorCode;
  }
}
