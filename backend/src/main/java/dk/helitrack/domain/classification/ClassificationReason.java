package dk.helitrack.domain.classification;

/**
 * Auditable reason explaining how an {@link AircraftClassification} decision was reached (Sub-Task
 * 1.3.4).
 */
public enum ClassificationReason {
  /** OpenSky emitter category 8 (Rotorcraft) and ICAO type table both confirm rotorcraft. */
  AGREEMENT_CATEGORY_8_AND_TYPE_TABLE,

  /** ICAO type table confirms rotorcraft while ADS-B emitter category is absent, 0, 1, or 13. */
  TYPE_TABLE_ROTORCRAFT_CATEGORY_MISSING,

  /**
   * ICAO type table confirms rotorcraft, overriding a conflicting non-8 ADS-B emitter category
   * (common when light helicopters are misconfigured as category 2 Light).
   */
  TYPE_TABLE_ROTORCRAFT_OVERRIDES_CATEGORY,

  /** OpenSky emitter category 8 (Rotorcraft) alone (ICAO type designator unknown or absent). */
  OPENSKY_CATEGORY_8_ONLY,

  /** OpenSky non-rotorcraft emitter category and ICAO type table both confirm non-helicopter. */
  AGREEMENT_NON_ROTORCRAFT_CATEGORY_AND_TYPE_TABLE,

  /** ICAO type table confirms non-helicopter while ADS-B emitter category is absent/unspecified. */
  TYPE_TABLE_NON_ROTORCRAFT_CATEGORY_MISSING,

  /**
   * ICAO type table confirms fixed-wing/non-rotorcraft, overriding an erroneous ADS-B emitter
   * category 8 broadcast.
   */
  TYPE_TABLE_NON_ROTORCRAFT_OVERRIDES_CATEGORY_8,

  /** Explicit non-rotorcraft OpenSky emitter category (2..7, 9..12, 14..20) with no type match. */
  OPENSKY_NON_ROTORCRAFT_CATEGORY_ONLY,

  /** Neither an informative ADS-B emitter category nor a known ICAO type designator is present. */
  UNKNOWN_INSUFFICIENT_EVIDENCE
}
