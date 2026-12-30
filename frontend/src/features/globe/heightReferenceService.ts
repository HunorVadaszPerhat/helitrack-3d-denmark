import type { TrackView } from '../../api/generated/model';

/** Exact international foot in metres. */
export const FEET_TO_METRES = 0.3048;

/**
 * Fixed Danish geoid separation N (height of Mean Sea Level above the WGS-84 ellipsoid).
 *
 * At Roskilde (EKRK), Mean Sea Level sits 36.6 m (120 ft) above the WGS-84 ellipsoid. Feature 2.4
 * replaces this fixed offset with a spatially varying Danish geoid grid behind the same {@link
 * GeoidModel} interface.
 */
export const DENMARK_FIXED_GEOID_OFFSET_METRES = 36.6;

/** Pluggable geoid undulation model: returns N = H_ellipsoid - H_MSL in metres at (lat, lon). */
export interface GeoidModel {
  readonly name: string;
  undulationMetres(latitudeDegrees: number, longitudeDegrees: number): number;
}

/** Phase 1 fixed-offset Danish geoid model (36.6 m at Roskilde). */
export const FIXED_DANISH_GEOID_MODEL: GeoidModel = {
  name: 'DENMARK_FIXED_36_6M',
  undulationMetres(): number {
    return DENMARK_FIXED_GEOID_OFFSET_METRES;
  },
};

/**
 * Single authoritative service for converting between WGS-84 ellipsoidal height and Mean Sea Level
 * (MSL) height across the frontend (Sub-Task 1.6.4, HT-GEO-01).
 *
 * <p>Formula: {@code h_ellipsoid = H_MSL + N(lat, lon)} where {@code N} is the geoid undulation
 * (positive in Denmark, ~36.6 m at Roskilde). Cesium places 3D objects by {@code h_ellipsoid};
 * omitting {@code N} draws MSL-referenced helicopters 120 ft too low.
 */
export class HeightReferenceService {
  private readonly geoidModel: GeoidModel;

  public constructor(geoidModel: GeoidModel = FIXED_DANISH_GEOID_MODEL) {
    this.geoidModel = geoidModel;
  }

  public get modelName(): string {
    return this.geoidModel.name;
  }

  /** Returns geoid undulation N (metres) at the given WGS-84 position. */
  public geoidUndulationMetres(latitudeDegrees: number, longitudeDegrees: number): number {
    return this.geoidModel.undulationMetres(latitudeDegrees, longitudeDegrees);
  }

  /** Converts a height above Mean Sea Level (metres) to WGS-84 ellipsoidal height (metres). */
  public mslToEllipsoidMetres(
    mslMetres: number,
    latitudeDegrees: number,
    longitudeDegrees: number
  ): number {
    return mslMetres + this.geoidUndulationMetres(latitudeDegrees, longitudeDegrees);
  }

  /** Converts a WGS-84 ellipsoidal height (metres) to height above Mean Sea Level (metres). */
  public ellipsoidToMslMetres(
    ellipsoidMetres: number,
    latitudeDegrees: number,
    longitudeDegrees: number
  ): number {
    return ellipsoidMetres - this.geoidUndulationMetres(latitudeDegrees, longitudeDegrees);
  }

  /** Converts a height above Mean Sea Level (feet) to WGS-84 ellipsoidal height (metres). */
  public mslFeetToEllipsoidMetres(
    mslFeet: number,
    latitudeDegrees: number,
    longitudeDegrees: number
  ): number {
    return this.mslToEllipsoidMetres(mslFeet * FEET_TO_METRES, latitudeDegrees, longitudeDegrees);
  }

  /**
   * Resolves the WGS-84 ellipsoidal height (metres) for rendering a {@link TrackView} on Cesium:
   *
   * 1. If {@code geometricAltitudeFeet} is present, it is already referenced to the WGS-84
   *    ellipsoid (per OpenSky / domain contract), so it is converted directly to metres without
   *    double-adding the geoid separation.
   * 2. Otherwise, if {@code pressureAltitudeFeet} is present, it is converted from sea-level
   *    datum to WGS-84 ellipsoid height via {@link #mslFeetToEllipsoidMetres}.
   * 3. If neither altitude is reported, places the track at sea level ({@code 0 m MSL} -> {@code
   *    +N m} ellipsoid).
   */
  public resolveTrackEllipsoidHeightMetres(
    track: Pick<
      TrackView,
      'latitude' | 'longitude' | 'geometricAltitudeFeet' | 'pressureAltitudeFeet'
    >
  ): number {
    if (track.geometricAltitudeFeet !== null && Number.isFinite(track.geometricAltitudeFeet)) {
      return track.geometricAltitudeFeet * FEET_TO_METRES;
    }
    if (track.pressureAltitudeFeet !== null && Number.isFinite(track.pressureAltitudeFeet)) {
      return this.mslFeetToEllipsoidMetres(
        track.pressureAltitudeFeet,
        track.latitude,
        track.longitude
      );
    }
    return this.mslToEllipsoidMetres(0, track.latitude, track.longitude);
  }
}

/** Shared singleton instance used by the 3D globe (HT-GEO-01). */
export const heightReferenceService = new HeightReferenceService();
