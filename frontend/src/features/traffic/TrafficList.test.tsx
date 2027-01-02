import { cleanup, fireEvent, render, screen, within } from '@testing-library/react';
import { useState } from 'react';
import { afterEach, describe, expect, it } from 'vitest';
import type { TrackView } from '../../api/generated/model';
import { TrackDetailPanel } from './TrackDetailPanel';
import { TrafficTable } from './TrafficTable';
import {
  isTrackStale,
  sortTracks,
  trackKey,
  type SortDirection,
  type TrafficSortColumn,
} from './trackSorting';

afterEach(() => {
  cleanup();
});

const FRESH_SIM: TrackView = {
  systemTrackNumber: 1,
  icao24: '458801',
  callsign: 'SIMR44A',
  squawk: '7000',
  emergencySquawk: false,
  aircraftClass: 'HELICOPTER',
  classificationConfidence: 'HIGH',
  sourceId: 'helitrack-simulator',
  provenance: 'SIMULATED',
  latitude: 55.5856,
  longitude: 12.1314,
  pressureAltitudeFeet: 1200,
  geometricAltitudeFeet: 1320,
  groundSpeedKnots: 85,
  trueTrackDegrees: 90,
  onGround: false,
  timeOfApplicability: '2026-12-30T09:59:55Z',
  timeOfReceipt: '2026-12-30T09:59:56Z',
  dataAgeSeconds: 5,
  freshness: 'FRESH',
  label: 'OPEN',
  fused: null,
  identity: {
    identity: 'NEUTRAL',
    setBy: 'RULE',
    reason: 'Identifies itself with address and callsign',
    operatorId: null,
    since: '2026-12-30T09:59:00Z',
  },
};

const STALE_SIM: TrackView = {
  systemTrackNumber: 2,
  icao24: '458803',
  callsign: 'SIMSHU1',
  squawk: '4311',
  emergencySquawk: false,
  aircraftClass: 'HELICOPTER',
  classificationConfidence: 'HIGH',
  sourceId: 'helitrack-simulator',
  provenance: 'SIMULATED',
  latitude: 55.5259,
  longitude: 8.5534,
  pressureAltitudeFeet: 1500,
  geometricAltitudeFeet: 1620,
  groundSpeedKnots: 135,
  trueTrackDegrees: 276,
  onGround: false,
  timeOfApplicability: '2026-12-30T09:57:55Z',
  timeOfReceipt: '2026-12-30T09:57:56Z',
  dataAgeSeconds: 125,
  freshness: 'STALE',
  label: 'OPEN',
  fused: null,
  identity: {
    identity: 'NEUTRAL',
    setBy: 'RULE',
    reason: 'Identifies itself with address and callsign',
    operatorId: null,
    since: '2026-12-30T09:59:00Z',
  },
};

const FRESH_LIVE_EMERG: TrackView = {
  systemTrackNumber: 3,
  icao24: '4581A2',
  callsign: 'OYHTR1',
  squawk: '7700',
  emergencySquawk: true,
  aircraftClass: 'HELICOPTER',
  classificationConfidence: 'HIGH',
  sourceId: 'opensky-live',
  provenance: 'LIVE',
  latitude: 55.618,
  longitude: 12.656,
  pressureAltitudeFeet: 2000,
  geometricAltitudeFeet: 2120,
  groundSpeedKnots: 120,
  trueTrackDegrees: 275,
  onGround: false,
  timeOfApplicability: '2026-12-30T09:59:50Z',
  timeOfReceipt: '2026-12-30T09:59:51Z',
  dataAgeSeconds: 10,
  freshness: 'FRESH',
  label: 'OPEN',
  fused: null,
  identity: {
    identity: 'NEUTRAL',
    setBy: 'RULE',
    reason: 'Identifies itself with address and callsign',
    operatorId: null,
    since: '2026-12-30T09:59:00Z',
  },
};

function InteractiveTrafficHarness({ tracks }: { tracks: readonly TrackView[] }) {
  const [sortColumn, setSortColumn] = useState<TrafficSortColumn>('callsign');
  const [sortDirection, setSortDirection] = useState<SortDirection>('asc');
  const [selectedKey, setSelectedKey] = useState<string>(trackKey(tracks[0]!));

  const sorted = sortTracks(tracks, sortColumn, sortDirection);
  const selected = sorted.find((t) => trackKey(t) === selectedKey) ?? null;

  const handleSort = (column: TrafficSortColumn) => {
    if (column === sortColumn) {
      setSortDirection((prev) => (prev === 'asc' ? 'desc' : 'asc'));
    } else {
      setSortColumn(column);
      setSortDirection('asc');
    }
  };

  return (
    <div>
      <TrafficTable
        tracks={sorted}
        sortColumn={sortColumn}
        sortDirection={sortDirection}
        selectedKey={selectedKey}
        onSort={handleSort}
        onSelect={(track) => setSelectedKey(trackKey(track))}
      />
      <TrackDetailPanel track={selected} onIdentityChanged={() => {}} />
    </div>
  );
}

describe('Traffic list and detail panel (1.5.4, HT-HMI-01, HT-HMI-02)', () => {
  it('3.6.3: shows the label of an aircraft', () => {
    const restricted: TrackView = { ...FRESH_SIM, label: 'RESTRICTED' };
    render(<InteractiveTrafficHarness tracks={[restricted, STALE_SIM]} />);
    expect(screen.getAllByText(/LABEL RESTRICTED/)).toHaveLength(1);
    expect(screen.getByText('Label (training)').nextSibling?.textContent).toBe('RESTRICTED');
  });

  it('marks tracks older than 60 s as stale with both an icon and explicit text, not colour alone', () => {
    expect(isTrackStale(FRESH_SIM)).toBe(false);
    expect(isTrackStale(STALE_SIM)).toBe(true);
    // Boundary check: 61 s is stale even if freshness label lags.
    expect(isTrackStale({ dataAgeSeconds: 61, freshness: 'FRESH' })).toBe(true);

    const { container } = render(
      <InteractiveTrafficHarness tracks={[FRESH_SIM, STALE_SIM, FRESH_LIVE_EMERG]} />
    );

    const rows = container.querySelectorAll('tbody tr');
    expect(rows.length).toBe(3);

    // Find the stale track row (SIMSHU1, 125 s old).
    const staleRow = Array.from(rows).find((row) => row.textContent?.includes('SIMSHU1'));
    expect(staleRow).toBeDefined();
    const staleQueries = within(staleRow as HTMLElement);
    expect(staleQueries.getByTestId('stale-icon').tagName.toLowerCase()).toBe('svg');
    expect(staleQueries.getByText('STALE')).toBeDefined();
    expect(staleQueries.getByText('125 s')).toBeDefined();

    // Find the fresh track row (SIMR44A, 5 s old).
    const freshRow = Array.from(rows).find((row) => row.textContent?.includes('SIMR44A'));
    expect(freshRow).toBeDefined();
    const freshQueries = within(freshRow as HTMLElement);
    expect(freshQueries.getByTestId('fresh-icon').tagName.toLowerCase()).toBe('svg');
    expect(freshQueries.getByText('FRESH')).toBeDefined();
    expect(freshQueries.getByText('5 s')).toBeDefined();
  });

  it('shows source, provenance, and age for every track and flags emergency squawks with text', () => {
    const { container } = render(
      <InteractiveTrafficHarness tracks={[FRESH_SIM, STALE_SIM, FRESH_LIVE_EMERG]} />
    );

    const rows = Array.from(container.querySelectorAll('tbody tr'));
    const liveRow = rows.find((row) => row.textContent?.includes('OYHTR1'));
    expect(liveRow).toBeDefined();
    expect(liveRow?.textContent).toContain('LIVE');
    expect(liveRow?.textContent).toContain('opensky-live');
    expect(liveRow?.textContent).toContain('EMERG 7700');
    expect(liveRow?.textContent).toContain('10 s');
  });

  it('sorts tracks by column and toggles ascending/descending order', () => {
    const { getByRole, container } = render(
      <InteractiveTrafficHarness tracks={[FRESH_SIM, STALE_SIM, FRESH_LIVE_EMERG]} />
    );

    // Click "Data Age" header -> ascending (5 s, 10 s, 125 s).
    fireEvent.click(getByRole('button', { name: /Data Age/i }));
    let rows = Array.from(container.querySelectorAll('tbody tr'));
    expect(rows[0]?.textContent).toContain('SIMR44A');
    expect(rows[1]?.textContent).toContain('OYHTR1');
    expect(rows[2]?.textContent).toContain('SIMSHU1');

    // Click "Data Age" again -> descending (125 s first).
    fireEvent.click(getByRole('button', { name: /Data Age/i }));
    rows = Array.from(container.querySelectorAll('tbody tr'));
    expect(rows[0]?.textContent).toContain('SIMSHU1');
    expect(rows[2]?.textContent).toContain('SIMR44A');
  });

  it('updates the aircraft detail panel when an operator selects another row', () => {
    const { getByLabelText, container } = render(
      <InteractiveTrafficHarness tracks={[FRESH_SIM, STALE_SIM, FRESH_LIVE_EMERG]} />
    );

    const detail = getByLabelText('Aircraft detail');
    expect(detail.textContent).toContain('SIMR44A');
    expect(detail.textContent).toContain('Track 1'); // HT-RAP-01 (3.3.1)

    // Click the OYHTR1 row.
    const liveRow = Array.from(container.querySelectorAll('tbody tr')).find((row) =>
      row.textContent?.includes('OYHTR1')
    );
    expect(liveRow).toBeDefined();
    fireEvent.click(liveRow as HTMLElement);

    expect(detail.textContent).toContain('OYHTR1');
    expect(detail.textContent).toContain('4581A2');
    expect(detail.textContent).toContain('opensky-live');
    expect(detail.textContent).toContain('EMERG 7700');
    expect(detail.textContent).toContain('2026-12-30T09:59:50Z');
  });

  it('never renders any timestamp without a trailing Z even if input carried a local offset', () => {
    const withLocalOffset: TrackView = {
      ...FRESH_SIM,
      timeOfApplicability: '2026-12-30T11:00:00+01:00',
      timeOfReceipt: '2026-12-30T11:00:01+01:00',
    };

    const { container } = render(<InteractiveTrafficHarness tracks={[withLocalOffset]} />);
    const timeElements = Array.from(container.querySelectorAll('code'))
      .map((el) => el.textContent?.trim() ?? '')
      .filter((value) => /\d{2}:\d{2}:\d{2}/.test(value));

    expect(timeElements).toEqual(['2026-12-30T10:00:00Z', '2026-12-30T10:00:01Z']);
    for (const renderedTime of timeElements) {
      expect(renderedTime.endsWith('Z')).toBe(true);
    }
    const text = container.textContent ?? '';
    expect(text).toContain('1,200 ft');
    expect(text).toContain('85 kt');
    expect(text).toContain('090° T');
  });
});
