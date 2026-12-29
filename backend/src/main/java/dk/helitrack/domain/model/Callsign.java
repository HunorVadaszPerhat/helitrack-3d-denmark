package dk.helitrack.domain.model;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Validated ICAO aircraft callsign / Mode S flight identification (ICAO Annex 10, Table 3-8).
 *
 * <p>Mode S broadcasts pad callsigns to 8 characters with trailing spaces; this value object trims
 * outer whitespace, canonicalizes to uppercase, and enforces 1 to 8 ASCII alphanumeric characters.
 */
public record Callsign(String value) {

  private static final Pattern VALID_CALLSIGN = Pattern.compile("^[A-Z0-9]{1,8}$");

  public Callsign {
    if (value == null) {
      throw new DomainValidationException(
          RejectionCause.INVALID_CALLSIGN, "Callsign must not be null");
    }
    String normalized = value.trim().toUpperCase(Locale.ROOT);
    if (!VALID_CALLSIGN.matcher(normalized).matches()) {
      throw new DomainValidationException(
          RejectionCause.INVALID_CALLSIGN,
          "Callsign must be 1 to 8 ASCII alphanumeric characters: '" + value + "'");
    }
    value = normalized;
  }

  public static Callsign of(String value) {
    return new Callsign(value);
  }
}
