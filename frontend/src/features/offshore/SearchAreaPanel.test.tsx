import { act, cleanup, fireEvent, render, screen, within } from '@testing-library/react';
import { MemoryRouter } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import * as api from '../../api/generated/helitrack';
import type {
  ProblemDetail,
  SearchAreaView,
  SearchConditionsView,
} from '../../api/generated/model';
import { circlePoints, describeSearchArea } from '../globe/searchCircles';
import { SearchAreaPanel } from './SearchAreaPanel';
import { allow, AS_OPERATOR } from '../../auth/testAccess';

vi.mock('../../api/generated/helitrack');

const headers = new Headers();
const AREA: SearchAreaView = {
  flightId: 'flight-1',
  callsign: 'SIMSHU1',
  provenance: 'SIMULATED',
  peopleOnBoard: 12,
  label: 'RESTRICTED',
  lastPosition: {
    source: 'TRACK',
    latitude: 56,
    longitude: 6.5,
    at: '2027-01-02T10:00:10Z',
    ageSeconds: 1210,
    place: null,
    errorNm: 1.5,
  },
  flownOn: { nauticalMiles: 30, towards: 'EKEB', until: '2027-01-02T10:15:00Z' },
  object: 'LIFE_RAFT',
  conditions: null,
  wind: {
    fromDegrees: 280,
    knots: 22,
    station: 'Thyborøn',
    observedAt: '2027-01-02T10:10:00Z',
    simulated: true,
  },
  drift: { towardsDegrees: 7, knots: 1.04 },
  circles: [0, 10, 30, 60].map((minutesAhead) => ({
    minutesAhead,
    at: `2027-01-02T10:${20 + (minutesAhead % 60)}:00Z`,
    latitude: 56,
    longitude: 6.51,
    radiusNm: 1.8 + minutesAhead / 100,
    driftNm: 0.33,
  })),
  helicopters: [
    {
      callsign: 'SIMRES1',
      icao24: '458804',
      label: 'RESTRICTED',
      nauticalMiles: 16.5,
      minutes: 8,
      onGround: true,
    },
  ],
};
const ENTERED: SearchConditionsView = {
  entry: 2,
  object: 'PERSON_IN_WATER',
  wind: null,
  current: { towardsDegrees: 90, knots: 1.5 },
  position: { latitude: 56.1, longitude: 6.8, at: '2027-01-02T10:19:33Z', errorNm: 2 },
  enteredBy: 'op-8',
  enteredAt: '2027-01-02T10:20:00Z',
};

const answer = (...areas: SearchAreaView[]) =>
  vi.mocked(api.offshoreSearchAreas).mockResolvedValue({
    status: 200,
    data: { evaluatedAt: new Date().toISOString(), areas },
    headers,
  });

const show = async () => {
  render(
    <MemoryRouter>
      <SearchAreaPanel flightId="flight-1" />
    </MemoryRouter>,
    allow(AS_OPERATOR)
  );
  await act(async () => {});
};

beforeEach(() => vi.useFakeTimers({ now: new Date('2027-01-02T10:20:20Z') }));
afterEach(() => {
  cleanup();
  vi.useRealTimers();
  vi.resetAllMocks();
});

describe('SearchAreaPanel (Sub-Task 3.5.4)', () => {
  it('shows the last position, the growing circle and the helicopters', async () => {
    answer({ ...AREA, flightId: 'other' }, AREA);
    await show();
    expect(screen.getByText(/56\.0000° N, 6\.5000° E, seen in the air picture 10:00Z/).textContent).toContain(
      '20 min ago. [!] It may have flown on: up to 30 NM towards EKEB by 10:15Z. The circles do not cover that'
    );
    expect(screen.getByText(/from 280° with 22 kt, Thyborøn 10:10Z \[SIMULATED\]/)).toBeTruthy();
    expect(screen.getByText(/Estimated from the wind, so the area is larger/)).toBeTruthy();
    expect(screen.getByText(/towards 007° with 1\.0 kt/)).toBeTruthy();
    const rows = within(screen.getByRole('table')).getAllByRole('row').slice(1);
    expect(rows.map((row) => row.textContent)).toEqual([
      expect.stringMatching(/^Now10:20Z.*1\.8 NM0\.3 NM$/),
      expect.stringContaining('+10 min'),
      expect.stringContaining('+30 min'),
      expect.stringContaining('+60 min'),
    ]);
    const helicopter = screen.getByText(/16\.5 NM, about 8 min, on the ground/);
    expect(helicopter.textContent).toContain('SIMRES1 [LABEL RESTRICTED]');
    expect(screen.getByText('Label (training)').nextSibling?.textContent).toBe('RESTRICTED');
  });

  it('says that there is no area without wind, and no helicopter', async () => {
    answer({ ...AREA, wind: null, drift: null, circles: [], helicopters: [], flownOn: null });
    await show();
    expect(screen.getByText(/Unknown\. Enter it, or no area/)).toBeTruthy();
    expect(screen.queryByRole('table')).toBeNull();
    expect(screen.getByText('None in the air picture.')).toBeTruthy();
    expect(screen.queryByText(/flown on/)).toBeNull();
  });

  it('keeps the last area if the server stops, and says so', async () => {
    answer(AREA);
    await show();
    vi.mocked(api.offshoreSearchAreas).mockRejectedValue(new Error('down'));
    await act(() => vi.advanceTimersByTimeAsync(1000));
    expect(screen.getByRole('alert').textContent).toContain('This area is the last known one');
    expect(screen.getByRole('table')).toBeTruthy();
  });

  it('sends what was typed, and nothing for what was left empty', async () => {
    answer(AREA);
    vi.mocked(api.enterOffshoreSearch).mockResolvedValue({ status: 200, data: ENTERED, headers });
    await show();
    fireEvent.change(screen.getByLabelText('Towards (degrees)'), { target: { value: '45' } });
    expect(screen.getByLabelText<HTMLInputElement>('Current speed (kt)').required).toBe(true);
    expect(screen.getByLabelText<HTMLInputElement>('Wind speed (kt)').required).toBe(false);
    fireEvent.change(screen.getByLabelText('Current speed (kt)'), { target: { value: '0.5' } });
    fireEvent.submit(screen.getByRole('form', { name: 'Search conditions' }));
    await act(async () => {});
    expect(api.enterOffshoreSearch).toHaveBeenCalledWith('flight-1', {
      entry: 0,
      object: 'LIFE_RAFT',
      wind: null,
      current: { towardsDegrees: 45, knots: 0.5 },
      position: null,
    });
  });

  it('starts from the last entry, and refuses nothing silently', async () => {
    answer({ ...AREA, conditions: ENTERED });
    vi.mocked(api.enterOffshoreSearch).mockResolvedValue({
      status: 409,
      data: { detail: 'changed by somebody else' } as ProblemDetail,
      headers,
    });
    await show();
    expect(screen.getByText(/towards 090° with 1\.5 kt, entered by op-8/)).toBeTruthy();
    fireEvent.submit(screen.getByRole('form', { name: 'Search conditions' }));
    await act(async () => {});
    expect(api.enterOffshoreSearch).toHaveBeenCalledWith('flight-1', {
      entry: 2,
      object: 'PERSON_IN_WATER',
      wind: null,
      current: ENTERED.current,
      position: ENTERED.position, // with its seconds
    });
    expect(screen.getByRole('alert').textContent).toContain('changed by somebody else');
  });
});

describe('search area on the globe', () => {
  it('describes it in one line', () => {
    expect(describeSearchArea({ ...AREA, label: 'OPEN', flownOn: null })).toBe(
      'SEARCH AREA SIMSHU1 [SIMULATED] · 12 on board · Life raft · radius 1.8 NM now, 2.4 NM in 60 min'
    );
    expect(describeSearchArea(AREA)).toContain('SIMSHU1 [LABEL RESTRICTED] [SIMULATED]');
    expect(describeSearchArea({ ...AREA, circles: [] })).toContain('the wind is unknown. It may');
  });

  it('draws a closed circle with the right radius', () => {
    const points = circlePoints({ ...AREA.circles[0]!, latitude: 60, longitude: 7, radiusNm: 6 });
    expect(points.slice(0, 2)).toEqual([7, 60.1]);
    expect(points.at(-1)).toBeCloseTo(60.1);
    // To the east, 6 NM are 0.2 degrees at 60 degrees north.
    expect(points[(90 / 5) * 2]).toBeCloseTo(7.2);
  });
});
