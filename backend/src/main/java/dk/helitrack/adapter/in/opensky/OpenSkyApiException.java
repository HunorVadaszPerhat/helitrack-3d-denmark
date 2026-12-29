package dk.helitrack.adapter.in.opensky;

/** Raised when an OpenSky {@code /states/all} REST API request fails or returns malformed data. */
public class OpenSkyApiException extends RuntimeException {

  private final int httpStatus;

  public OpenSkyApiException(String message) {
    super(message);
    this.httpStatus = -1;
  }

  public OpenSkyApiException(String message, Throwable cause) {
    super(message, cause);
    this.httpStatus = -1;
  }

  public OpenSkyApiException(String message, int httpStatus, Throwable cause) {
    super(message, cause);
    this.httpStatus = httpStatus;
  }

  /** Returns the HTTP status code when available, or {@code -1} for transport/parse errors. */
  public int httpStatus() {
    return httpStatus;
  }
}
