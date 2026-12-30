package dk.helitrack.domain.airspace;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-domain parser for ICAO Doc 8126 NOTAM Q-lines and activation windows (Sub-Task 2.5.6).
 *
 * <p>Supports parsing standalone {@code Q)} lines as well as full NOTAM texts containing {@code
 * Q)}, {@code B)} (UTC start {@code YYMMDDHHMM}), {@code C)} (UTC end {@code YYMMDDHHMM}), and
 * {@code E)} plain-language description.
 */
public final class NotamParser {

  private static final Pattern Q_LINE_PATTERN =
      Pattern.compile(
          "(?:^|\\s)Q\\)\\s*([A-Z]{4})/(Q[A-Z]{4})/([IVK]{1,2})/([NBOMK]{1,3})/([AEWK]{1,2})/(\\d{3})/(\\d{3})/(\\d{2})(\\d{2})([NS])(\\d{3})(\\d{2})([EW])(\\d{3})(?:\\s|$)");

  private static final Pattern NOTAM_ID_PATTERN = Pattern.compile("\\b([A-Z]\\d{4}/\\d{2})\\b");
  private static final Pattern FIELD_B_PATTERN = Pattern.compile("\\bB\\)\\s*(\\d{10})\\b");
  private static final Pattern FIELD_C_PATTERN =
      Pattern.compile("\\bC\\)\\s*(\\d{10})(?:\\s*EST)?\\b");
  private static final Pattern FIELD_E_PATTERN =
      Pattern.compile("\\bE\\)\\s*(.+?)(?=\\s+[FG]\\)|\\)?$)", Pattern.DOTALL);
  private static final Pattern DESIGNATOR_PATTERN =
      Pattern.compile("\\b(EK[A-Z]{1,3}-\\d{1,4}(?:-[A-Z0-9]+)?)\\b");

  private static final DateTimeFormatter NOTAM_TIME_FORMAT =
      DateTimeFormatter.ofPattern("yyMMddHHmm");

  private NotamParser() {}

  /** Parses an ICAO NOTAM Q-line (either standalone or embedded in a full NOTAM message). */
  public static NotamQLine parseQLine(String text) {
    if (text == null || text.isBlank()) {
      throw new IllegalArgumentException("NOTAM Q-line text must not be blank");
    }
    String normalized = text.trim();
    if (!normalized.contains("Q)")) {
      normalized = "Q) " + normalized;
    }

    Matcher matcher = Q_LINE_PATTERN.matcher(normalized);
    if (!matcher.find()) {
      throw new IllegalArgumentException("Invalid ICAO NOTAM Q-line format: " + text.trim());
    }

    String fir = matcher.group(1);
    String qCode = matcher.group(2);
    String traffic = matcher.group(3);
    String purpose = matcher.group(4);
    String scope = matcher.group(5);
    int lowerFl = Integer.parseInt(matcher.group(6));
    int upperFl = Integer.parseInt(matcher.group(7));

    double latDeg = Integer.parseInt(matcher.group(8));
    double latMin = Integer.parseInt(matcher.group(9));
    if (latMin >= 60) {
      throw new IllegalArgumentException("Invalid latitude minutes in Q-line: " + latMin);
    }
    double latitude = latDeg + latMin / 60.0;
    if ("S".equals(matcher.group(10))) {
      latitude = -latitude;
    }

    double lonDeg = Integer.parseInt(matcher.group(11));
    double lonMin = Integer.parseInt(matcher.group(12));
    if (lonMin >= 60) {
      throw new IllegalArgumentException("Invalid longitude minutes in Q-line: " + lonMin);
    }
    double longitude = lonDeg + lonMin / 60.0;
    if ("W".equals(matcher.group(13))) {
      longitude = -longitude;
    }

    int radiusNm = Integer.parseInt(matcher.group(14));

    return new NotamQLine(
        fir, qCode, traffic, purpose, scope, lowerFl, upperFl, latitude, longitude, radiusNm);
  }

  /**
   * Parses a NOTAM message containing a {@code Q)} line and {@code B)}/{@code C)} UTC validity
   * timestamps into a {@link TemporaryActivation}.
   *
   * @param notamText raw ICAO NOTAM text
   * @param fallbackDesignator optional explicit airspace designator (used if provided, otherwise
   *     extracted from the {@code E)} line)
   */
  public static TemporaryActivation parseActivation(String notamText, String fallbackDesignator) {
    if (notamText == null || notamText.isBlank()) {
      throw new IllegalArgumentException("NOTAM text must not be blank");
    }

    NotamQLine qLine = parseQLine(notamText);

    Matcher bMatcher = FIELD_B_PATTERN.matcher(notamText);
    if (!bMatcher.find()) {
      throw new IllegalArgumentException("NOTAM missing B) start time (YYMMDDHHMM UTC)");
    }
    Matcher cMatcher = FIELD_C_PATTERN.matcher(notamText);
    if (!cMatcher.find()) {
      throw new IllegalArgumentException(
          "NOTAM missing finite C) end time (YYMMDDHHMM UTC) for temporary activation");
    }

    Instant activeFrom = parseNotamInstant(bMatcher.group(1));
    Instant activeUntil = parseNotamInstant(cMatcher.group(1));

    Matcher idMatcher = NOTAM_ID_PATTERN.matcher(notamText);
    String id = idMatcher.find() ? idMatcher.group(1) : "NOTAM-" + qLine.qCode() + "-" + bMatcher.group(1);

    String fieldE = "";
    Matcher eMatcher = FIELD_E_PATTERN.matcher(notamText);
    if (eMatcher.find()) {
      fieldE = eMatcher.group(1).replaceAll("\\s+", " ").trim();
    }

    String designator =
        (fallbackDesignator != null && !fallbackDesignator.isBlank())
            ? fallbackDesignator.trim().toUpperCase()
            : extractDesignator(fieldE);

    String reason =
        fieldE.isBlank()
            ? "NOTAM " + id + " (" + qLine.qCode() + ")"
            : "NOTAM " + id + " (" + qLine.qCode() + "): " + fieldE;

    return new TemporaryActivation(
        id,
        designator,
        ActivationSource.NOTAM,
        activeFrom,
        activeUntil,
        qLine.toLowerLimit(),
        qLine.toUpperLimit(),
        reason,
        notamText.trim());
  }

  private static Instant parseNotamInstant(String yyMMddHHmm) {
    try {
      LocalDateTime dateTime = LocalDateTime.parse(yyMMddHHmm, NOTAM_TIME_FORMAT);
      return dateTime.toInstant(ZoneOffset.UTC);
    } catch (DateTimeParseException ex) {
      throw new IllegalArgumentException("Invalid NOTAM timestamp: " + yyMMddHHmm, ex);
    }
  }

  private static String extractDesignator(String fieldE) {
    Matcher m = DESIGNATOR_PATTERN.matcher(fieldE.toUpperCase());
    if (m.find()) {
      return m.group(1);
    }
    throw new IllegalArgumentException(
        "Could not determine target airspace designator from NOTAM E) line; supply designator explicitly");
  }
}
