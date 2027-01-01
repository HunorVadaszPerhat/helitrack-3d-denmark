import ms from 'milsymbol';
import type { Identity, TrackView } from '../../api/generated/model';

/**
 * APP-6 map symbols for tracks, drawn by milsymbol (Sub-Task 3.3.3).
 *
 * Every identity has its own frame shape as well as its own colour, so the symbol can be read
 * without colour (HT-HMI-02). This module pulls in the whole symbol library (about 200 kB
 * compressed): load it lazily, never from the startup bundle.
 */

/** Fourth digit of the symbol code: whose side it is on. */
const IDENTITY_DIGIT: Record<Identity, string> = {
  UNKNOWN: '1',
  FRIEND: '3',
  NEUTRAL: '4',
  SUSPECT: '5',
};

/** milsymbol size; the frame is about 1.2 times this wide, in CSS pixels. */
const SYMBOL_SIZE = 28;

/** The direction arrow moves in steps, so that the globe does not need a new image every second. */
const DIRECTION_STEP_DEGREES = 10;

export interface TrackSymbol {
  /** SVG as a data URI, drawn for the given pixel ratio. */
  image: string;
  /** Size on screen in CSS pixels. */
  width: number;
  height: number;
  /** From the centre of the image to the point that marks the aircraft, in CSS pixels. */
  offsetX: number;
  offsetY: number;
}

export type SymbolTrack = Pick<TrackView, 'aircraftClass' | 'provenance'> & {
  identity: { identity: Identity };
  trueTrackDegrees?: number | null;
};

/** 20-digit symbol code of APP-6 (D) and MIL-STD-2525D. */
export function symbolCode(track: SymbolTrack): string {
  const context = track.provenance === 'SIMULATED' ? '2' : '0'; // 2 adds the letter S: simulation
  // Only a helicopter gets an icon. An empty frame means: an aircraft, type not known.
  const entity = track.aircraftClass === 'HELICOPTER' ? '120200' : '000000';
  return `10${context}${IDENTITY_DIGIT[track.identity.identity]}01` + `0000${entity}0000`;
}

const cache = new Map<string, TrackSymbol>();

/**
 * @param pixelRatio device pixels per CSS pixel: 2 at 200% zoom. The image gets that many more
 *     pixels while its size on screen stays the same, so it stays sharp.
 */
export function trackSymbol(track: SymbolTrack, pixelRatio = 1): TrackSymbol {
  const code = symbolCode(track);
  const direction =
    track.trueTrackDegrees == null
      ? undefined
      : (Math.round(track.trueTrackDegrees / DIRECTION_STEP_DEGREES) * DIRECTION_STEP_DEGREES) % 360;
  const key = `${code}/${direction}/${pixelRatio}`;
  const cached = cache.get(key);
  if (cached) return cached;

  const symbol = new ms.Symbol(code, {
    size: SYMBOL_SIZE * pixelRatio,
    direction,
    civilianColor: false, // Otherwise civil aircraft are purple, whatever their identity
    outlineColor: '#ffffff', // Visible on dark sea and light land
    outlineWidth: 3,
  });
  const size = symbol.getSize();
  const anchor = symbol.getAnchor();
  const result = {
    image: 'data:image/svg+xml;utf8,' + encodeURIComponent(symbol.asSVG()),
    width: size.width / pixelRatio,
    height: size.height / pixelRatio,
    offsetX: (size.width / 2 - anchor.x) / pixelRatio,
    offsetY: (size.height / 2 - anchor.y) / pixelRatio,
  };
  cache.set(key, result);
  return result;
}
