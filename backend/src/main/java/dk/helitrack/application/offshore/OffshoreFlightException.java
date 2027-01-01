package dk.helitrack.application.offshore;

import dk.helitrack.application.traffic.ApiErrorCode;
import java.util.Objects;

/** A step that was refused. The flight is as it was before (Sub-Task 3.5.1). */
public final class OffshoreFlightException extends RuntimeException {

  private final ApiErrorCode errorCode;

  public OffshoreFlightException(ApiErrorCode errorCode, String message, Throwable cause) {
    super(message, cause);
    this.errorCode = Objects.requireNonNull(errorCode, "errorCode must not be null");
  }

  public ApiErrorCode errorCode() {
    return errorCode;
  }
}
