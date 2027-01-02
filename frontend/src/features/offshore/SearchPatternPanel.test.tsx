import { act, cleanup, fireEvent, render, screen, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import * as api from '../../api/generated/helitrack';
import type {
  ProblemDetail,
  SearchAreaView,
  SearchPatternView,
} from '../../api/generated/model';
import { SearchPatternPanel } from './SearchPatternPanel';
import { sketch } from './searchPatternModel';

vi.mock('../../api/generated/helitrack');

const headers = new Headers();
const AREA = {
  flightId: 'flight-1',
  callsign: 'SIMSHU1',
  provenance: 'SIMULATED',
  lastPosition: { source: 'TRACK', at: '2027-01-02T10:00:10Z' },
  conditions: null,
} as SearchAreaView;
const PATTERN: SearchPatternView = {
  kind: 'SECTOR',
  calculatedAt: '2027-01-02T10:20:00Z',
  at: '2027-01-02T10:50:00Z',
  trackSpacingNm: 1,
  knots: 90,
  centre: { latitude: 60, longitude: 7 },
  radiusNm: 1.8,
  reachNm: 1,
  coversArea: false,
  start: { latitude: 60, longitude: 7 },
  legs: [
    { number: 1, courseDegrees: 0, turnDegrees: 0, lengthNm: 1, end: { latitude: 60.01667, longitude: 7 } },
    { number: 2, courseDegrees: 120, turnDegrees: 120, lengthNm: 1, end: { latitude: 60.00833, longitude: 7.02887 } },
    { number: 3, courseDegrees: 240, turnDegrees: 120, lengthNm: 1, end: { latitude: 60, longitude: 7 } },
    { number: 4, courseDegrees: 240, turnDegrees: 0, lengthNm: 1, end: { latitude: 59.99167, longitude: 6.97113 } },
  ],
  lengthNm: 9,
  flightMinutes: 6,
  onSceneMinutes: 8,
  driftMeanwhileNm: 0.1,
  fileName: 'SIMSHU1-sector-SIMULATED.gpx',
  gpx: '<gpx/>',
};

const calculate = async () => {
  fireEvent.change(screen.getByLabelText('Pattern'), { target: { value: 'SECTOR' } });
  fireEvent.change(screen.getByLabelText('Track spacing (NM)'), { target: { value: '1' } });
  fireEvent.submit(screen.getByRole('form'));
  await act(async () => {});
};

afterEach(() => {
  cleanup();
  vi.resetAllMocks();
  vi.restoreAllMocks();
});

describe('SearchPatternPanel (Sub-Task 3.5.5)', () => {
  it('shows the legs, and says what the pattern does not reach', async () => {
    vi.mocked(api.offshoreSearchPattern).mockResolvedValue({ status: 200, data: PATTERN, headers });
    render(<SearchPatternPanel area={AREA} />);
    expect(screen.getByLabelText<HTMLInputElement>('Track spacing (NM)').value).toBe('');
    await calculate();
    expect(api.offshoreSearchPattern).toHaveBeenCalledWith('flight-1', {
      kind: 'SECTOR',
      minutesAhead: 30,
      trackSpacingNm: 1,
      knots: 90,
    });
    expect(screen.getByText(/It reaches 1\.00 NM from the centre.* 1\.8 NM\. The rest is not searched/)).toBeTruthy();
    const rows = within(screen.getByRole('table')).getAllByRole('row').slice(1);
    expect(rows.map((row) => row.textContent)).toEqual([
      expect.stringMatching(/^1start000°1\.00 NM/),
      expect.stringMatching(/^2right 120°120°1\.00 NM/),
      expect.stringMatching(/^3right 120°240°1\.00 NM/),
      expect.stringMatching(/^4straight on240°1\.00 NM/),
    ]);
    expect(screen.getByText(/6 min at 90 kt.*plan 8 min/)).toBeTruthy();
    expect(screen.queryByRole('alert')).toBeNull();
  });

  it('warns when the conditions have changed since', async () => {
    vi.mocked(api.offshoreSearchPattern).mockResolvedValue({ status: 200, data: PATTERN, headers });
    const { rerender } = render(<SearchPatternPanel area={AREA} />);
    await calculate();
    const conditions = { entry: 1 } as SearchAreaView['conditions'];
    rerender(<SearchPatternPanel area={{ ...AREA, conditions }} />);
    expect(screen.getByRole('alert').textContent).toContain('Calculate the pattern again');
  });

  it('shows why it was refused, and no old pattern next to it', async () => {
    vi.mocked(api.offshoreSearchPattern).mockResolvedValue({ status: 200, data: PATTERN, headers });
    render(<SearchPatternPanel area={AREA} />);
    await calculate();
    vi.mocked(api.offshoreSearchPattern).mockResolvedValue({
      status: 400,
      data: { detail: 'This track spacing needs 799 legs' } as ProblemDetail,
      headers,
    });
    await calculate();
    expect(screen.getByRole('alert').textContent).toContain('needs 799 legs');
    expect(screen.queryByRole('table')).toBeNull();
  });

  it('draws the pattern with north up', () => {
    const { points, radius, middle } = sketch(PATTERN);
    // 126 pixels from the middle to the edge are 1.8 miles.
    expect(radius).toBeCloseTo(126);
    expect(points[0]).toEqual({ x: middle, y: middle });
    expect(points[1]!.x).toBeCloseTo(150);
    expect(points[1]!.y).toBeCloseTo(80, 0);
    expect(points[2]!.x).toBeCloseTo(150 + 60.6, 0);
    expect(points[2]!.y).toBeCloseTo(115, 0);
  });
});
