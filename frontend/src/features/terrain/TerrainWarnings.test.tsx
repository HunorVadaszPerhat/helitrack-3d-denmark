import { act, cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { TerrainWarning, TerrainWarningStatus } from '../../api/generated/model';
import { TerrainWarnings, TerrainWarningsBar } from './TerrainWarnings';
import { allow, AS_OPERATOR } from '../../auth/testAccess';

const warning: TerrainWarning = {
  alertId: 'ALT-1',
  systemTrackNumber: 7,
  icao24: '458821',
  callsign: 'SIMTWS1',
  provenance: 'SIMULATED',
  label: 'OPEN',
  kind: 'TERRAIN',
  level: 'WARNING',
  state: 'ACTIVE',
  reason: 'Ground of 492 ft ahead, 20 s left. Aircraft at 450 ft, level.',
  secondsLeft: 16.6,
  raisedAt: '2027-01-01T08:00:00Z',
  acknowledged: false,
};

const status: TerrainWarningStatus = {
  evaluatedAt: '2027-01-01T08:00:03Z',
  terrainLoaded: true,
  obstaclesKnown: true,
  watched: 3,
  gaps: [
    { icao24: '458822', callsign: null, provenance: 'LIVE', label: 'OPEN', gap: 'NO_HEIGHT' },
  ],
  warnings: [],
};

const text = () => screen.getByRole('region', { name: 'Terrain warnings' }).textContent ?? '';

afterEach(() => {
  cleanup();
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

describe('Terrain warnings (3.4.3)', () => {
  it('HT-TWS-03: always says that it is advisory and not for navigation', () => {
    const { rerender } = render(<TerrainWarningsBar view={undefined} />);
    for (const view of [
      undefined,
      { status: null, current: false },
      { status, current: true },
      { status: { ...status, terrainLoaded: false }, current: true },
      { status: { ...status, warnings: [warning] }, current: true },
    ]) {
      rerender(<TerrainWarningsBar view={view} />);
      expect(text()).toContain('Advisory only, not for navigation');
    }
  });

  it('shows how many aircraft are watched, and why the others are not', () => {
    render(<TerrainWarningsBar view={{ status, current: true }} />);
    expect(text()).toContain('[ON] 3 of 4 airborne aircraft watched');
    expect(text()).toContain('458822 [LIVE]: no height above sea level');
  });

  it('3.6.3: says which aircraft are restricted', () => {
    const gaps = status.gaps.map((gap) => ({ ...gap, label: 'RESTRICTED' as const }));
    const warnings = [{ ...warning, label: 'RESTRICTED' as const }];
    render(<TerrainWarningsBar view={{ status: { ...status, gaps, warnings }, current: true }} />);
    expect(text()).toContain('WARNING SIMTWS1 [LABEL RESTRICTED] [SIMULATED]');
    expect(text()).toContain('458822 [LABEL RESTRICTED] [LIVE]');
  });

  it('does not confuse "no danger" with "not checked"', () => {
    const { rerender } = render(
      <TerrainWarningsBar
        view={{ status: { ...status, terrainLoaded: false, obstaclesKnown: false }, current: true }}
      />
    );
    expect(text()).toContain('[NORTH SEA ONLY] No terrain is loaded, so land is not checked');
    expect(text()).toContain('3 of 4 airborne aircraft watched');
    expect(text()).toContain('Wind turbines not available');
    rerender(
      <TerrainWarningsBar view={{ status: { ...status, warnings: [warning] }, current: false }} />
    );
    expect(text()).not.toContain('[ON]');
    expect(screen.getByRole('alert').textContent).toContain(
      '[ERROR] Terrain warnings are not available. These are the last known ones'
    );
  });

  it('shows a warning with words, not only with a colour', () => {
    render(
      <TerrainWarningsBar view={{ status: { ...status, warnings: [warning] }, current: true }} />
    );
    const alert = screen.getByRole('alert').textContent;
    expect(alert).toContain('WARNING SIMTWS1 [SIMULATED] · Ground of 492 ft ahead');
    expect(alert).toContain('Now: 17 s');
    expect(screen.queryByRole('button', { name: /Clear/ })).toBeNull();
  });

  it('shows an observer everything, and no buttons', () => {
    const over = { ...warning, state: 'ENDED' as const, secondsLeft: null };
    render(
      <TerrainWarningsBar view={{ status: { ...status, warnings: [over] }, current: true }} />,
      allow(['SEE_PICTURE'])
    );
    expect(text()).toContain('Not acknowledged yet');
    expect(screen.queryByRole('button')).toBeNull();
  });

  it('lets an operator clear only what is no longer dangerous', () => {
    const { rerender } = render(<TerrainWarningsBar view={undefined} />, allow(AS_OPERATOR));
    for (const state of ['ENDED', 'NO_DATA'] as const) {
      const over = { ...warning, state, secondsLeft: null };
      rerender(
        <TerrainWarningsBar view={{ status: { ...status, warnings: [over] }, current: true }} />
      );
      expect(screen.getByRole('button', { name: 'Clear terrain warning for SIMTWS1' })).toBeTruthy();
      expect(screen.getByRole('alert').textContent).not.toContain('Now:');
    }
  });
});

describe('Terrain warnings with a server', () => {
  let answer: () => Promise<Response>;
  const requests: string[] = [];

  beforeEach(() => {
    vi.useFakeTimers();
    requests.length = 0;
    vi.stubGlobal('fetch', (url: string, init?: RequestInit) => {
      if (init?.method === 'POST') {
        requests.push(`${url} ${String(init.body ?? '')}`);
        return Promise.resolve(new Response('{}', { status: 400 }));
      }
      return answer();
    });
  });

  const pass = (ms: number) => act(() => vi.advanceTimersByTimeAsync(ms));
  const say = (value: TerrainWarningStatus) => () =>
    Promise.resolve(new Response(JSON.stringify(value)));

  it('notices that the monitor has stopped, and that it runs again', async () => {
    answer = say(status);
    render(<TerrainWarnings />, allow(AS_OPERATOR));
    await pass(1000);
    expect(text()).toContain('[ON]');
    await pass(6000); // Answers, but always with the same old result.
    expect(text()).toContain('not available');
    answer = say({ ...status, evaluatedAt: '2027-01-01T08:00:20Z' });
    await pass(1000);
    expect(text()).toContain('[ON]');
    answer = () => Promise.reject(new Error('no network'));
    await pass(1000);
    expect(text()).toContain('not available');
  });

  it('acknowledges, and says so if it did not work', async () => {
    answer = say({ ...status, warnings: [warning] });
    render(<TerrainWarnings />, allow(AS_OPERATOR));
    await pass(1000);
    fireEvent.click(
      screen.getByRole('button', { name: 'Acknowledge terrain warning for SIMTWS1' })
    );
    await pass(0);
    expect(requests).toEqual(['/api/v1/alerts/ALT-1/acknowledge ']);
    expect(screen.getByRole('alert').textContent).toContain('The alert was not changed');
  });
});
