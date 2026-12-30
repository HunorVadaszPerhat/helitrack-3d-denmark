package dk.helitrack.domain.airspace;

import java.util.Objects;

/**
 * Structured representation of an ICAO Doc 8126 NOTAM Q-line (Sub-Task 2.5.6).
 *
 * <p>Example: {@code Q) EKDK/QRTCA/IV/BO/W/000/035/5508N01454E015}
 * <ul>
 *   <li>{@code fir}: Copenhagen FIR ({@code EKDK})
 *   <li>{@code qCode}: 5-letter NOTAM code ({@code QRTCA} = Temporary Restricted Area Activated)
 *   <li>{@code lowerFl} / {@code upperFl}: 3-digit flight levels ({@code 000} = SFC, {@code 999} =
 *       UNL)
 *   <li>{@code centerLatitude}, {@code centerLongitude}, {@code radiusNm}: circular area of
 *       influence in decimal WGS-84 degrees and nautical miles
 * </ul>
 */
public record NotamQLine(
    String fir,
    String qCode,
    String traffic,
    String purpose,
    String scope,
    int lowerFl,
    int upperFl,
    double centerLatitude,
    double centerLongitude,
    int radiusNm) {

  public NotamQLine {
    Objects.requireNonNull(fir, "fir must not be null");
    Objects.requireNonNull(qCode, "qCode must not be null");
    Objects.requireNonNull(traffic, "traffic must not be null");
    Objects.requireNonNull(purpose, "purpose must not be null");
    Objects.requireNonNull(scope, "scope must not be null");
    if (lowerFl < 0 || lowerFl > 999 || upperFl < 0 || upperFl > 999 || upperFl < lowerFl) {
      throw new IllegalArgumentException(
          "Invalid Q-line flight level band: " + lowerFl + "/" + upperFl);
    }
    if (!Double.isFinite(centerLatitude) || centerLatitude < -90.0 || centerLatitude > 90.0) {
      throw new IllegalArgumentException("Invalid Q-line latitude: " + centerLatitude);
    }
    if (!Double.isFinite(centerLongitude) || centerLongitude < -180.0 || centerLongitude > 180.0) {
      throw new IllegalArgumentException("Invalid Q-line longitude: " + centerLongitude);
    }
    if (radiusNm < 0 || radiusNm > 999) {
      throw new IllegalArgumentException("Invalid Q-line radiusNm: " + radiusNm);
    }
  }

  /** Converts the Q-line lower flight level into a typed {@link VerticalLimit}. */
  public VerticalLimit toLowerLimit() {
    return lowerFl == 0 ? VerticalLimit.sfc() : new VerticalLimit(lowerFl, VerticalDatum.FL);
  }

  /** Converts the Q-line upper flight level into a typed {@link VerticalLimit}. */
  public VerticalLimit toUpperLimit() {
    return upperFl >= 999
        ? new VerticalLimit(0, VerticalDatum.UNL)
        : new VerticalLimit(upperFl, VerticalDatum.FL);
  }

  /**
   * Returns {@code true} if the Q-code indicates an airspace activation (condition code {@code CA}
   * = Activated for subjects such as {@code RT}, {@code RR}, {@code RD}, {@code RP}, {@code RM}).
   */
  public boolean isAirspaceActivation() {
    return qCode.length() == 5 && qCode.startsWith("QR") && qCode.endsWith("CA");
  }
}
