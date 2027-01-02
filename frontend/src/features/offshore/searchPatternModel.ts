import type { SearchAreaView, SearchPatternView, SearchPointView } from '../../api/generated/model';
import { SearchPatternKind } from '../../api/generated/model';

export const PATTERN_TEXT: Record<SearchPatternKind, string> = {
  EXPANDING_SQUARE: 'Expanding square',
  PARALLEL_TRACK: 'Parallel track',
  SECTOR: 'Sector search',
};

/** Each pattern fits another situation. From the US Coast Guard Auxiliary guide. */
export const PATTERN_USE: Record<SearchPatternKind, string> = {
  EXPANDING_SQUARE: 'For a small area, when the position is known within close limits.',
  PARALLEL_TRACK: 'For a large area, when the position is only approximate.',
  SECTOR:
    'For a small area, when the position is known well. Every leg is one track spacing long, and every third one leads over the centre.',
};

/** "right 90°", or "straight on" where a sector search flies over the centre. */
export function describeTurn(number: number, turnDegrees: number): string {
  if (number === 1) return 'start';
  if (turnDegrees === 0) return 'straight on';
  return `${turnDegrees > 0 ? 'right' : 'left'} ${Math.abs(turnDegrees)}°`;
}

/**
 * What a pattern was calculated from, as far as people can change it. The drift goes on all the
 * time, so the pattern has its own time and is not compared with that.
 */
export const basisOf = ({ conditions, lastPosition }: SearchAreaView): string =>
  `${conditions?.entry ?? 0} ${lastPosition.source} ${lastPosition.at}`;

const SIZE = 300;
const MARGIN = 24;

/** The pattern as a drawing with north up, in pixels. Over a few miles the earth is flat enough. */
export function sketch({ centre, radiusNm, start, legs }: SearchPatternView) {
  const miles = ({ latitude, longitude }: SearchPointView) => ({
    east: (longitude - centre.longitude) * 60 * Math.cos((centre.latitude * Math.PI) / 180),
    north: (latitude - centre.latitude) * 60,
  });
  const track = [start, ...legs.map((leg) => leg.end)].map(miles);
  const reach = Math.max(
    radiusNm,
    ...track.map(({ east, north }) => Math.max(Math.abs(east), Math.abs(north)))
  );
  const scale = (SIZE / 2 - MARGIN) / reach;
  return {
    size: SIZE,
    middle: SIZE / 2,
    radius: radiusNm * scale,
    points: track.map(({ east, north }) => ({
      x: SIZE / 2 + east * scale,
      y: SIZE / 2 - north * scale,
    })),
  };
}
