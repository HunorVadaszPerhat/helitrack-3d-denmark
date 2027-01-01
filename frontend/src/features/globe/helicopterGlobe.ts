import {
  Cartesian2,
  Cartesian3,
  Color,
  DistanceDisplayCondition,
  HeadingPitchRoll,
  HorizontalOrigin,
  Math as CesiumMath,
  Quaternion,
  Transforms,
  VerticalOrigin,
} from 'cesium';
import type { TrackView } from '../../api/generated/model';
import {
  formatAltitudeFeet,
  formatDataAge,
  formatDegreesTrue,
  formatPositionQuality,
  formatSpeedKnots,
} from '../../shared/aviationFormat';
import { isTrackStale } from '../traffic/trackSorting';
import { heightReferenceService } from './heightReferenceService';

/** Local glTF 2.0 procedural helicopter model (nose along +X, Y-up, zero external assets). */
export const HELICOPTER_MODEL_URL = '/models/helicopter.gltf';

/** Camera distance threshold switching between close-up 3D glTF model and distant symbol. */
export const MODEL_MAX_DISTANCE_METRES = 15_000;

export const MODEL_DISTANCE_CONDITION = new DistanceDisplayCondition(
  0.0,
  MODEL_MAX_DISTANCE_METRES
);
export const SYMBOL_DISTANCE_CONDITION = new DistanceDisplayCondition(
  MODEL_MAX_DISTANCE_METRES,
  Number.POSITIVE_INFINITY
);

export const LABEL_PIXEL_OFFSET = new Cartesian2(18, -14);
export const LABEL_BACKGROUND_COLOR = Color.fromCssColorString('rgba(11, 17, 23, 0.85)');

/**
 * Local inline SVG symbol for distant tracks (pointing North/up; rotated by -trueTrackDegrees
 * on the globe). Zero network requests.
 */
export const HELICOPTER_SYMBOL_DATA_URI =
  'data:image/svg+xml;utf8,' +
  encodeURIComponent(
    '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 32 32" width="32" height="32">' +
      '<circle cx="16" cy="14" r="10" fill="none" stroke="#4aa8ff" stroke-width="2" stroke-dasharray="3 2"/>' +
      '<path d="M16 3 L21 18 L16 15 L11 18 Z" fill="#f5b942" stroke="#0b1117" stroke-width="1.2"/>' +
      '<line x1="16" y1="15" x2="16" y2="28" stroke="#f5b942" stroke-width="2.2" stroke-linecap="round"/>' +
      '<line x1="12" y1="27" x2="20" y2="27" stroke="#f5b942" stroke-width="2" stroke-linecap="round"/>' +
      '</svg>'
  );

/**
 * Converts a track's WGS-84 position and altitude into Cesium Earth-centred Cartesian3
 * coordinates via the single {@link heightReferenceService} (HT-GEO-01, HT-GEO-02).
 */
export function trackToCartesian3(
  track: Pick<TrackView, 'latitude' | 'longitude' | 'geometricAltitudeFeet' | 'pressureAltitudeFeet'>
): Cartesian3 {
  const ellipsoidHeightMetres = heightReferenceService.resolveTrackEllipsoidHeightMetres(track);
  return Cartesian3.fromDegrees(track.longitude, track.latitude, ellipsoidHeightMetres);
}

/**
 * Computes the Cesium orientation quaternion aligning the glTF model's +X nose axis along
 * {@code trueTrackDegrees} (000 = North, 090 = East, 180 = South, 270 = West).
 */
export function computeTrackOrientation(
  position: Cartesian3,
  trueTrackDegrees: number | null,
  pitchDegrees = 0,
  rollDegrees = 0
): Quaternion {
  const trackDeg = trueTrackDegrees ?? 0;
  // In Cesium ENU frames, heading=0 points +X East; subtracting 90 deg aligns +X with True North at 000.
  const hpr = new HeadingPitchRoll(
    CesiumMath.toRadians(trackDeg - 90),
    CesiumMath.toRadians(pitchDegrees),
    CesiumMath.toRadians(rollDegrees)
  );
  return Transforms.headingPitchRollQuaternion(position, hpr);
}

/**
 * Formats the multi-line operator data block shown beside each helicopter on the 3D globe
 * (Sub-Tasks 1.6.3 & 3.3.2, HT-HMI-01, HT-HMI-02, HT-RAP-02).
 */
export function formatTrackDataBlock(track: TrackView): string {
  const ident = track.callsign ?? track.icao24;
  const provTag =
    track.provenance === 'SIMULATED' ? 'SIM' : track.provenance === 'LIVE' ? 'LIVE' : 'RPL';
  const staleSuffix = isTrackStale(track) ? ' [!] STALE' : '';
  const alt = formatAltitudeFeet(track.pressureAltitudeFeet ?? track.geometricAltitudeFeet);
  const spd = formatSpeedKnots(track.groundSpeedKnots);
  const trk = formatDegreesTrue(track.trueTrackDegrees);
  const age = formatDataAge(track.dataAgeSeconds);

  const sensors = track.fused?.sensors.length ? track.fused.sensors.join(' + ') : track.sourceId;
  const quality = formatPositionQuality(track.fused);

  return (
    `${ident} [${provTag}]${staleSuffix}\n${alt} · ${spd} · ${trk}\n` +
    `${sensors} · ${age}\nPOS ${quality}`
  );
}

export const LABEL_HORIZONTAL_ORIGIN = HorizontalOrigin.LEFT;
export const LABEL_VERTICAL_ORIGIN = VerticalOrigin.CENTER;

/**
 * Representative simulated Esbjerg westbound climbout track (Scenario S1) used for verification
 * tests and offline demonstration when no live backend poll is active.
 */
export const ESBJERG_WESTBOUND_CLIMBOUT_SAMPLE: TrackView = {
  systemTrackNumber: 1,
  icao24: '458803',
  callsign: 'SIMSHU1',
  squawk: '4311',
  emergencySquawk: false,
  aircraftClass: 'HELICOPTER',
  classificationConfidence: 'HIGH',
  sourceId: 'helitrack-simulator',
  provenance: 'SIMULATED',
  latitude: 55.545,
  longitude: 8.2,
  pressureAltitudeFeet: 1500,
  geometricAltitudeFeet: 1620,
  groundSpeedKnots: 135,
  trueTrackDegrees: 276,
  onGround: false,
  timeOfApplicability: '2026-12-30T10:00:00Z',
  timeOfReceipt: '2026-12-30T10:00:01Z',
  dataAgeSeconds: 2,
  freshness: 'FRESH',
  fused: null,
};
