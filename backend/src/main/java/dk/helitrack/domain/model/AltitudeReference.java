package dk.helitrack.domain.model;

/**
 * Vertical datum against which an altitude is measured (HT-DOM-02).
 *
 * <p>Mixing vertical references—for example comparing transponder pressure altitude (1013.25 hPa)
 * directly against mean sea level or WGS-84 ellipsoid height—introduces hundreds of feet of error
 * at low helicopter altitudes.
 */
public enum AltitudeReference {
  /** Barometric altitude referenced to the International Standard Atmosphere (1013.25 hPa). */
  STANDARD_PRESSURE_1013_25_HPA,

  /** Geometric height above the mathematical WGS-84 reference ellipsoid (GNSS / Cesium). */
  WGS84_ELLIPSOID,

  /** Orthometric height above mean sea level / geoid (DVR90 in Denmark, EGM2008 offshore). */
  MEAN_SEA_LEVEL,

  /** Height above local terrain or sea surface (AGL). */
  GROUND_LEVEL
}
