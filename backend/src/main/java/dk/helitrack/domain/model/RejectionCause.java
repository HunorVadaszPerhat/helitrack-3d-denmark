package dk.helitrack.domain.model;

/**
 * Categorized reasons why an incoming surveillance value or position report is rejected by the
 * domain model (HT-DOM-01).
 */
public enum RejectionCause {
  INVALID_ICAO24,
  INVALID_CALLSIGN,
  INVALID_SQUAWK,
  INVALID_ALTITUDE,
  INVALID_ALTITUDE_REFERENCE,
  INVALID_GROUND_SPEED,
  INVALID_TRUE_TRACK,
  INVALID_VERTICAL_RATE,
  INVALID_POSITION,
  INVALID_SOURCE,
  INVALID_QUALITY,
  INVALID_TIMESTAMP,
  OUT_OF_ORDER_LATE,
  DUPLICATE_REPORT,
  MISMATCHED_TRACK_KEY,
  INVALID_ATTITUDE,
  MISSING_PROVENANCE
}
