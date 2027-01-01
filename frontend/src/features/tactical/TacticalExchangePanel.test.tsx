import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import type { TacticalExchangeStatus } from '../../api/generated/model';
import { TacticalExchangePanel } from './TacticalExchangePanel';

const on: TacticalExchangeStatus = {
  enabled: true,
  provenance: 'SIMULATED',
  releasedIdentities: ['NEUTRAL'],
  releasedTracks: [{ systemTrackNumber: 1, icao24: '458801', callsign: 'SIMR44A' }],
  clients: ['/127.0.0.1:50000'],
  contacts: [
    {
      uid: 'ANDROID-1',
      callsign: null,
      claimedAffiliation: 'FRIEND',
      provenance: 'SIMULATED',
      latitude: 55.07,
      longitude: 14.75,
      ageSeconds: 4,
    },
  ],
};

describe('Tactical exchange panel (3.3.5)', () => {
  it('shows what leaves, to whom, and that received contacts are not verified', () => {
    render(<TacticalExchangePanel status={on} />);
    const panel = screen.getByRole('region', { name: 'Tactical exchange' });
    expect(panel.textContent).toContain('Releases SIMULATED tracks with identity NEUTRAL');
    expect(panel.textContent).toContain('Released now (1): SIMR44A');
    expect(panel.textContent).toContain('/127.0.0.1:50000');
    expect(panel.textContent).toContain('Received, not verified (1)');
    expect(panel.textContent).toContain('ANDROID-1 [EXTERNAL · SIMULATED] · claims FRIEND');
  });

  it('does not confuse off, no answer, and a rule that allows nothing', () => {
    const { rerender } = render(<TacticalExchangePanel status={{ ...on, enabled: false }} />);
    expect(screen.getByText(/\[OFF\] No track leaves HeliTrack/)).toBeTruthy();
    rerender(<TacticalExchangePanel status={null} />);
    expect(screen.getByRole('alert').textContent).toContain('not available');
    rerender(
      <TacticalExchangePanel status={{ ...on, releasedIdentities: [], releasedTracks: [] }} />
    );
    expect(screen.getByText(/no identity is allowed/)).toBeTruthy();
  });
});
