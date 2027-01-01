import { describe, expect, it } from 'vitest';
import type { InterferenceArea } from '../../api/generated/model';
import { describeInterference, interferenceKey } from './interferenceAreas';

const area: InterferenceArea = {
  provenance: 'SIMULATED',
  suspicion: 'SPOOFING',
  south: 55,
  west: 14.5,
  north: 55.25,
  east: 15,
  integrityDrops: 0,
  positionJumps: 2,
  since: '2027-01-01T08:02:05Z',
  lastSignAt: '2027-01-01T08:03:00Z',
};

describe('Interference areas (3.3.4)', () => {
  it('says in words what is suspected, where, why, and from which kind of data', () => {
    const text = describeInterference(area);
    expect(text).toContain('SUSPECTED SPOOFING [SIMULATED]');
    expect(text).toContain('55.00–55.25° N, 14.50–15.00° E');
    expect(text).toContain('2 aircraft jumped');
    expect(text).not.toContain('integrity');
  });

  it('keeps live and simulated marks of the same place apart', () => {
    expect(interferenceKey(area)).not.toBe(interferenceKey({ ...area, provenance: 'LIVE' }));
  });
});
