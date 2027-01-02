import { act, cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { TrackView } from '../../api/generated/model';
import { allow, AS_OPERATOR } from '../../auth/testAccess';
import { TrafficPage } from './TrafficPage';

const track = (icao24: string, callsign: string, pressureAltitudeFeet: number): TrackView => ({
  systemTrackNumber: Number.parseInt(icao24.slice(-2), 10),
  icao24,
  callsign,
  squawk: null,
  emergencySquawk: false,
  aircraftClass: 'HELICOPTER',
  classificationConfidence: 'HIGH',
  sourceId: 'helitrack-simulator',
  provenance: 'SIMULATED',
  latitude: 55.5,
  longitude: 12.1,
  pressureAltitudeFeet,
  geometricAltitudeFeet: null,
  groundSpeedKnots: 85,
  trueTrackDegrees: 90,
  onGround: false,
  timeOfApplicability: '2027-01-01T08:00:00Z',
  timeOfReceipt: '2027-01-01T08:00:01Z',
  dataAgeSeconds: 1,
  freshness: 'FRESH',
  label: 'OPEN',
  fused: null,
  identity: {
    identity: 'NEUTRAL',
    setBy: 'RULE',
    reason: 'Identifies itself',
    operatorId: null,
    since: '2027-01-01T07:59:00Z',
  },
});

describe('Traffic page keeps itself up to date (HT-HMI-01)', () => {
  let tracks: TrackView[];
  let answer: (url: string) => Promise<Response>;
  const respond = () =>
    Promise.resolve(
      new Response(
        JSON.stringify({ evaluatedAt: '2027-01-01T08:00:01Z', totalCount: tracks.length, tracks })
      )
    );

  beforeEach(() => {
    vi.useFakeTimers();
    tracks = [track('458801', 'SIMA', 1500), track('458802', 'SIMB', 900)];
    answer = respond;
    vi.stubGlobal('fetch', (url: string) =>
      url.includes('/identity') ? Promise.resolve(new Response('[]')) : answer(url)
    );
  });

  afterEach(() => {
    cleanup();
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  const pass = (ms: number) => act(() => vi.advanceTimersByTimeAsync(ms));
  const row = (callsign: string) => screen.getByRole('row', { name: new RegExp(callsign) });
  const detail = () => screen.getByRole('complementary', { name: 'Aircraft detail' });

  it('shows new values without a click', async () => {
    render(<TrafficPage />, allow(AS_OPERATOR));
    await pass(0);
    expect(row('SIMA').textContent).toContain('1,500 ft');
    tracks = [track('458801', 'SIMA', 491)];
    await pass(2000);
    expect(row('SIMA').textContent).toContain('491 ft');
  });

  it('lets the data grow old when the server stops, and recovers by itself', async () => {
    render(<TrafficPage />, allow(AS_OPERATOR));
    await pass(0);
    expect(row('SIMA').textContent).toContain('FRESH1 s');
    answer = () => Promise.reject(new TypeError('Failed to fetch'));
    await pass(30_000);
    expect(row('SIMA').textContent).toContain('FRESH31 s');
    expect(screen.getByRole('alert').textContent).toContain('The server does not answer');
    answer = () => Promise.resolve(new Response('', { status: 502 })); // From a proxy.
    await pass(31_000);
    expect(row('SIMA').textContent).toContain('STALE62 s');
    expect(screen.getByRole('alert').textContent).toContain('The server does not answer');

    answer = respond;
    await pass(2000);
    expect(row('SIMA').textContent).toContain('FRESH');
    expect(screen.queryByRole('alert')).toBeNull();
  });

  it('never moves a half-written reason to another aircraft', async () => {
    render(<TrafficPage />, allow(AS_OPERATOR));
    await pass(0);
    fireEvent.click(screen.getByRole('button', { name: /Altitude/ }));
    fireEvent.change(screen.getByLabelText(/Reason/), { target: { value: 'No answer' } });

    tracks = [track('458801', 'SIMA', 1500), track('458802', 'SIMB', 2500)]; // New order.
    await pass(2000);
    expect(detail().textContent).toContain('SIMA');
    expect(screen.getByLabelText<HTMLInputElement>(/Reason/).value).toBe('No answer');

    tracks = [track('458802', 'SIMB', 2500)];
    await pass(2000);
    expect(detail().textContent).toContain('no longer in the list');
  });

  it('ignores a late answer to an old filter', async () => {
    let release = () => {};
    answer = async (url) => {
      if (!url.includes('provenance')) await new Promise<void>((done) => (release = done));
      tracks = url.includes('LIVE') ? [] : [track('458801', 'SIMA', 1500)];
      return respond();
    };
    render(<TrafficPage />, allow(AS_OPERATOR));
    await pass(0);
    fireEvent.change(screen.getByLabelText('Source'), { target: { value: 'LIVE' } });
    await pass(0);
    release();
    await pass(0);
    expect(screen.queryByRole('row', { name: /SIMA/ })).toBeNull();
  });
});
