package dk.helitrack.adapter.in.opensky;

/**
 * Raised when an OpenSky OAuth2 access token cannot be acquired, parsed, or validated.
 *
 * <p>Messages must never include {@code client_secret} or bearer token values.
 */
public class OpenSkyTokenException extends RuntimeException {

  public OpenSkyTokenException(String message) {
    super(message);
  }

  public OpenSkyTokenException(String message, Throwable cause) {
    super(message, cause);
  }
}
