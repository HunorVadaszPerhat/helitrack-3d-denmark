import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import * as api from '../../api/generated/helitrack';
import type { FlightInPhaseView, OffshoreAlertingStatus } from '../../api/generated/model';
import { OffshoreAlarms, OffshoreAlarmsBar } from './OffshoreAlarms';
import { allow, AS_OPERATOR } from '../../auth/testAccess';

vi.mock('../../api/generated/helitrack');

const headers = new Headers();
const ALERT: FlightInPhaseView = {
  alertId: 'ALT-1',
  acknowledged: false,
  flightId: '7d9c6a52-0000-4000-8000-000000000001',
  callsign: 'SIMSHU1',
  provenance: 'SIMULATED',
  peopleOnBoard: 12,
  phase: {
    phase: 'ALERT',
    code: 'ALERFA',
    cause: 'MISSED_CALL',
    startsAt: '2027-01-02T10:23:00Z',
    secondsLeft: -65,
  },
  nextPhase: {
    phase: 'DISTRESS',
    code: 'DETRESFA',
    cause: 'MISSED_CALL',
    startsAt: '2027-01-02T10:30:00Z',
    secondsLeft: 355,
  },
  expectedCall: 'POSITION',
  expectedPlace: 'Alpha',
  expectedAt: '2027-01-02T10:20:00Z',
};
const STATUS: OffshoreAlertingStatus = {
  evaluatedAt: '2027-01-02T10:24:05Z',
  flightsCurrent: true,
  activeFlights: 2,
  inPhase: [],
};

const tones = vi.fn();
class FakeAudio {
  static state = 'running';
  state = FakeAudio.state;
  currentTime = 0;
  destination = {};
  createGain = () => ({ gain: {}, connect: vi.fn() });
  createOscillator = () => ({ frequency: {}, connect: vi.fn(), start: tones, stop: vi.fn() });
  resume = () => {
    this.state = 'running';
    return Promise.resolve();
  };
  close = () => Promise.resolve();
}

const text = () => screen.getByRole('region', { name: 'Offshore alerting' }).textContent ?? '';
const bar = (view: Parameters<typeof OffshoreAlarmsBar>[0]['view']) => (
  <MemoryRouter>
    <OffshoreAlarmsBar view={view} />
  </MemoryRouter>
);
const withFlights = (...inPhase: FlightInPhaseView[]) =>
  bar({ status: { ...STATUS, inPhase }, current: true });

beforeEach(() => {
  FakeAudio.state = 'running';
  vi.stubGlobal('AudioContext', FakeAudio);
});

afterEach(() => {
  cleanup();
  vi.useRealTimers();
  vi.unstubAllGlobals();
  vi.clearAllMocks();
});

describe('Offshore alarms (3.5.3)', () => {
  it('says who is missing, how many are on board, why, and what comes next', () => {
    const { rerender } = render(withFlights(ALERT), allow(AS_OPERATOR));
    expect(text()).toContain('▲▲ ALERT (ALERFA) SIMSHU1 [SIMULATED] · 12 on board');
    expect(text()).toContain('Nothing heard. Missing: Position at Alpha, expected');
    expect(text()).toContain('1:05 in this phase, DISTRESS in 5:55');
    expect(text()).toContain('[ON] 2 active, 1 missing');

    const fuel = { ...ALERT.phase, phase: 'DISTRESS', code: 'DETRESFA', cause: 'FUEL' } as const;
    rerender(withFlights({ ...ALERT, phase: fuel, nextPhase: null }));
    expect(text()).toContain('Fuel used up by the plan since');
    const silent = { ...ALERT.phase, phase: 'UNCERTAINTY', cause: 'NO_CONTACT' } as const;
    rerender(withFlights({ ...ALERT, phase: silent }));
    expect(text()).toContain('No answer since');
  });

  it('does not confuse "none missing" with "nobody watches"', () => {
    const { rerender } = render(bar({ status: STATUS, current: true }), allow(AS_OPERATOR));
    expect(text()).toContain('[ON] 2 active, 0 missing');
    expect(screen.getByRole('alert').textContent).toBe('');

    rerender(bar({ status: { ...STATUS, inPhase: [ALERT] }, current: false }));
    expect(text()).not.toContain('[ON]');
    expect(text()).toContain('[ERROR] Nobody watches the offshore flights');
    expect(text()).toContain('the last known ones');

    rerender(bar({ status: { ...STATUS, flightsCurrent: false }, current: true }));
    expect(text()).not.toContain('[ON]');
    expect(text()).toContain('Alarms still start for the 2 flights known before');
  });

  it('sounds until every alarm is acknowledged', () => {
    vi.useFakeTimers();
    const { rerender } = render(withFlights(ALERT, { ...ALERT, alertId: 'ALT-2' }), allow(AS_OPERATOR));
    expect(tones).toHaveBeenCalledTimes(2);
    act(() => void vi.advanceTimersByTime(3000));
    expect(tones).toHaveBeenCalledTimes(4);

    const seen = { ...ALERT, acknowledged: true };
    rerender(withFlights(seen, { ...ALERT, alertId: 'ALT-2' }));
    act(() => void vi.advanceTimersByTime(3000));
    expect(tones).toHaveBeenCalledTimes(6);
    rerender(withFlights(seen));
    act(() => void vi.advanceTimersByTime(9000));
    expect(tones).toHaveBeenCalledTimes(6);
    expect(text()).toContain('· Acknowledged');
  });

  it('shows the alarm to an observer, but without a sound that only others can stop', () => {
    render(withFlights(ALERT), allow(['SEE_PICTURE']));
    expect(text()).toContain('ALERT (ALERFA) SIMSHU1');
    expect(text()).toContain('· Not acknowledged yet');
    expect(screen.queryByRole('button')).toBeNull();
    expect(tones).not.toHaveBeenCalled();
  });

  it('says so when the browser blocks the sound, and sounds after the first click', async () => {
    FakeAudio.state = 'suspended';
    render(withFlights(ALERT), allow(AS_OPERATOR));
    expect(text()).toContain('The browser blocks the alarm sound');
    expect(tones).not.toHaveBeenCalled();
    await act(async () => void fireEvent.pointerDown(window));
    expect(tones).toHaveBeenCalledTimes(2);
    expect(text()).not.toContain('blocks the alarm sound');
  });

  it('polls, and acknowledges', async () => {
    vi.mocked(api.offshoreAlerting).mockResolvedValue({
      status: 200,
      data: { ...STATUS, inPhase: [ALERT] },
      headers,
    });
    vi.mocked(api.acknowledgeAlert).mockRejectedValue(new Error('down'));
    render(
      <MemoryRouter>
        <OffshoreAlarms />
      </MemoryRouter>,
      allow(AS_OPERATOR)
    );
    fireEvent.click(await screen.findByRole('button', { name: 'Acknowledge alert of SIMSHU1' }));
    await waitFor(() => expect(text()).toContain('may not have been acknowledged'));
    expect(api.acknowledgeAlert).toHaveBeenCalledWith('ALT-1');
  });
});
