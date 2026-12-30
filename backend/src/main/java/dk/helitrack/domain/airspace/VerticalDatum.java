package dk.helitrack.domain.airspace;

/**
 * Vertical reference datum in which an airspace floor or ceiling is published (Sub-Task 2.5.1;
 * {@code HT-AIR-02}).
 */
public enum VerticalDatum {
  /** Surface / ground or sea level (always 0 ft AGL). */
  SFC,
  /** Feet Above Ground Level (AGL). */
  AGL,
  /** Feet Above Mean Sea Level (QNH-corrected altitude). */
  AMSL,
  /** Flight Level (hundreds of feet referenced to standard pressure 1013.25 hPa). */
  FL,
  /** Unlimited upper vertical boundary. */
  UNL
}
