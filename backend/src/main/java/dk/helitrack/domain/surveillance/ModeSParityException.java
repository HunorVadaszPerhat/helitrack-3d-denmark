package dk.helitrack.domain.surveillance;

/**
 * Exception thrown when a 1090ES / Mode S frame fails its 24-bit CRC parity check ({@code
 * HT-SUR-01}; Sub-Task 3.2.1).
 */
public final class ModeSParityException extends RuntimeException {
  public ModeSParityException(String message) {
    super(message);
  }
}
