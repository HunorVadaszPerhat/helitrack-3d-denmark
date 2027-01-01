import { describe, expect, it } from 'vitest';
import type { TrackView } from '../../api/generated/model';
import { formatPositionQuality } from '../../shared/aviationFormat';
import { ESBJERG_WESTBOUND_CLIMBOUT_SAMPLE, formatTrackDataBlock } from '../globe/helicopterGlobe';
import { onePerAircraft } from './fusedTracks';

const fused = {
  latitude: 55.5,
  longitude: 8.3,
  uncertainty95Metres: 46.4,
  accuracyAssumed: false,
  sensors: ['opensky-live', 'own-receiver'],
  timeOfApplicability: '2026-12-30T10:00:05Z',
};
const openSky: TrackView = {
  ...ESBJERG_WESTBOUND_CLIMBOUT_SAMPLE,
  sourceId: 'opensky-live',
  timeOfApplicability: '2026-12-30T10:00:00Z',
  fused,
};
const receiver: TrackView = {
  ...openSky,
  sourceId: 'own-receiver',
  timeOfApplicability: '2026-12-30T10:00:05Z',
};

describe('Fused tracks (3.3.2)', () => {
  it('HT-RAP-01: shows one aircraft seen by two sensors once, at the fused position', () => {
    const other = { ...openSky, systemTrackNumber: 2, fused: null };
    const result = onePerAircraft([openSky, receiver, other]);

    expect(result).toHaveLength(2);
    expect(result[0]).toMatchObject({
      sourceId: 'own-receiver',
      latitude: 55.5,
      longitude: 8.3,
    });
    expect(result[1]).toEqual(other);
  });

  it('HT-RAP-02, HT-SUR-03: the data block names the sensors and the position quality', () => {
    const block = formatTrackDataBlock(receiver);
    expect(block).toContain('opensky-live + own-receiver');
    expect(block).toContain('±47 m');
  });

  it('says when the quality is an assumption or unknown', () => {
    expect(formatPositionQuality(fused)).toBe('±47 m');
    expect(formatPositionQuality({ ...fused, accuracyAssumed: true })).toBe('±47 m (assumed)');
    expect(formatPositionQuality({ ...fused, uncertainty95Metres: 22_700 })).toBe('±22.7 km');
    expect(formatPositionQuality(null)).toBe('unknown');
  });
});
