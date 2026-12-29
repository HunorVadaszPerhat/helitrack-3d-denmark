package dk.helitrack.domain.model;

import java.util.regex.Pattern;

/**
 * Validated Mode A 12-bit octal transponder squawk code (4 octal digits, {@code 0000} to {@code
 * 7777}) (HT-DOM-01).
 *
 * <p>Rejects any code containing digits {@code 8} or {@code 9} (such as {@code 7800}) and exposes
 * ICAO emergency code predicates for hijack ({@code 7500}), radio failure ({@code 7600}), and
 * general emergency ({@code 7700}).
 */
public record Squawk(String code) {

  public static final String HIJACK_CODE = "7500";
  public static final String RADIO_FAILURE_CODE = "7600";
  public static final String EMERGENCY_CODE = "7700";

  private static final Pattern OCTAL_4_DIGITS = Pattern.compile("^[0-7]{4}$");

  public Squawk {
    if (code == null) {
      throw new DomainValidationException(
          RejectionCause.INVALID_SQUAWK, "Squawk code must not be null");
    }
    String normalized = code.trim();
    if (!OCTAL_4_DIGITS.matcher(normalized).matches()) {
      throw new DomainValidationException(
          RejectionCause.INVALID_SQUAWK,
          "Squawk code must be exactly 4 octal digits (0-7): '" + code + "'");
    }
    code = normalized;
  }

  public static Squawk of(String code) {
    return new Squawk(code);
  }

  public boolean isHijack() {
    return HIJACK_CODE.equals(code);
  }

  public boolean isRadioFailure() {
    return RADIO_FAILURE_CODE.equals(code);
  }

  public boolean isEmergency() {
    return EMERGENCY_CODE.equals(code);
  }

  public boolean isSpecialEmergencyCode() {
    return isHijack() || isRadioFailure() || isEmergency();
  }
}
