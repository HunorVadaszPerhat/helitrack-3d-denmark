package dk.helitrack.domain.airspace;

/**
 * Operational airspace volume categories supported in Danish and North Sea airspace (Sub-Task
 * 2.5.1).
 */
public enum AirspaceType {
  /** Aerodrome Control Zone (e.g. Kastrup CTR). */
  CTR,
  /** Terminal Control Area (e.g. Copenhagen TMA). */
  TMA,
  /** Restricted area (EK R-...). */
  RESTRICTED,
  /** Danger area (EK D-..., e.g. offshore firing ranges). */
  DANGER,
  /** Military training or temporary segregated area (EK TSA / EK M-...). */
  MILITARY,
  /** Helicopter Traffic Zone (HTZ, e.g. offshore helideck or Esbjerg corridor). */
  HELICOPTER_ZONE
}
