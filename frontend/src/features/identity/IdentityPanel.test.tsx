import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import * as api from '../../api/generated/helitrack';
import type { TrackIdentityView } from '../../api/generated/model';
import { ESBJERG_WESTBOUND_CLIMBOUT_SAMPLE as TRACK } from '../globe/helicopterGlobe';
import { IdentityPanel } from './IdentityPanel';
import { allow, AS_OPERATOR } from '../../auth/testAccess';

vi.mock('../../api/generated/helitrack');

const SUSPECT: TrackIdentityView = {
  identity: 'SUSPECT',
  setBy: 'OPERATOR',
  reason: 'Ignores radio',
  operatorId: 'op-7',
  since: '2026-12-30T10:05:00Z',
};
const headers = new Headers();

const button = (name: string) => screen.getByRole('button', { name }) as HTMLButtonElement;
const type = (label: RegExp, value: string) =>
  fireEvent.change(screen.getByLabelText(label), { target: { value } });

beforeEach(() => {
  vi.mocked(api.trackIdentityHistory).mockResolvedValue({
    status: 200,
    data: [
      { previous: 'UNKNOWN', current: TRACK.identity },
      { previous: 'NEUTRAL', current: SUSPECT },
    ],
    headers,
  });
});
afterEach(() => {
  cleanup();
  vi.resetAllMocks();
});

describe('Identity panel (3.3.3)', () => {
  it('sends a change only with a reason, then shows it', async () => {
    vi.mocked(api.setTrackIdentity).mockResolvedValue({ status: 200, data: SUSPECT, headers });
    const onChanged = vi.fn();
    render(<IdentityPanel track={TRACK} onChanged={onChanged} />, allow(AS_OPERATOR));
    expect(screen.queryByRole('button', { name: 'Let rules decide' })).toBeNull();

    type(/New identity/, 'SUSPECT');
    type(/Reason/, '   ');
    expect(button('Set identity').disabled).toBe(true);
    type(/Reason/, 'Ignores radio');
    fireEvent.click(button('Set identity'));

    await waitFor(() => expect(onChanged).toHaveBeenCalledOnce());
    expect(api.setTrackIdentity).toHaveBeenCalledWith(TRACK.systemTrackNumber, {
      icao24: TRACK.icao24,
      identity: 'SUSPECT',
      reason: 'Ignores radio',
    });
    expect(screen.getByText('Set by op-7: Ignores radio')).toBeDefined();
    expect(button('Let rules decide').disabled).toBe(true); // Needs a reason of its own
  });

  it('shows why a change was refused and keeps the text', async () => {
    vi.mocked(api.setTrackIdentity).mockResolvedValue({
      status: 503,
      data: {
        type: '',
        title: '',
        status: 503,
        detail: 'The change could not be recorded',
        instance: '',
        errorCode: 'HT_IDENTITY_LOG_UNAVAILABLE',
      },
      headers,
    });
    const onChanged = vi.fn();
    render(<IdentityPanel track={TRACK} onChanged={onChanged} />, allow(AS_OPERATOR));
    type(/Reason/, 'Ignores radio');
    fireEvent.click(button('Set identity'));

    expect((await screen.findByRole('alert')).textContent).toContain('could not be recorded');
    expect((screen.getByLabelText(/Reason/) as HTMLInputElement).value).toBe('Ignores radio');
    expect(onChanged).not.toHaveBeenCalled();
  });

  it('lists the recorded changes, newest first', async () => {
    render(<IdentityPanel track={TRACK} onChanged={() => {}} />, allow(AS_OPERATOR));
    await screen.findByText('Recorded changes (2)');
    const items = screen.getAllByRole('listitem', { hidden: true });
    expect(items[0]!.textContent).toContain('NEUTRAL → SUSPECT, Set by op-7: Ignores radio');
    expect(items[1]!.textContent).toContain('UNKNOWN → NEUTRAL, Set by rule');
  });

  it('shows an observer the identity, and neither the form nor who has changed it', () => {
    render(<IdentityPanel track={TRACK} onChanged={() => {}} />, allow(['SEE_PICTURE']));
    expect(screen.getByText(/Set by rule/)).toBeTruthy();
    expect(screen.queryByRole('button')).toBeNull();
    expect(api.trackIdentityHistory).not.toHaveBeenCalled();
  });
});
