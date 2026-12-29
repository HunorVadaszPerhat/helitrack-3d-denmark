package dk.helitrack.domain.model;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Validated 24-bit ICAO aircraft airframe address (ICAO Annex 10, Vol. III), canonicalized to 6
 * uppercase hexadecimal digits (HT-DOM-01).
 *
 * <p>Rejects non-hexadecimal values (such as {@code ZZZZZZ}), wrong lengths, and the ICAO reserved
 * all-zeros ({@code 000000}) and all-ones ({@code FFFFFF}) addresses. Denmark's national ICAO
 * allocation spans {@code 458000} through {@code 45FFFF}.
 */
public record Icao24(String hex) {

  private static final Pattern HEX_24_BIT = Pattern.compile("^[0-9A-F]{6}$");
  private static final int DANISH_BLOCK_START = 0x458000;
  private static final int DANISH_BLOCK_END = 0x45FFFF;

  public Icao24 {
    if (hex == null) {
      throw new DomainValidationException(
          RejectionCause.INVALID_ICAO24, "ICAO24 address must not be null");
    }
    String normalized = hex.trim().toUpperCase(Locale.ROOT);
    if (!HEX_24_BIT.matcher(normalized).matches()) {
      throw new DomainValidationException(
          RejectionCause.INVALID_ICAO24,
          "ICAO24 address must be exactly 6 hexadecimal characters: '" + hex + "'");
    }
    if ("000000".equals(normalized) || "FFFFFF".equals(normalized)) {
      throw new DomainValidationException(
          RejectionCause.INVALID_ICAO24, "ICAO24 address is reserved and invalid: " + normalized);
    }
    hex = normalized;
  }

  public static Icao24 of(String hex) {
    return new Icao24(hex);
  }

  /** Returns the numeric 24-bit unsigned integer value of this address. */
  public int intValue() {
    return Integer.parseInt(hex, 16);
  }

  /** Returns {@code true} if this airframe address falls inside Denmark's ICAO allocation block. */
  public boolean isDanishAllocation() {
    int numeric = intValue();
    return numeric >= DANISH_BLOCK_START && numeric <= DANISH_BLOCK_END;
  }
}
