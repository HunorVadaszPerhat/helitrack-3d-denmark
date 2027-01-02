import { act, cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import * as api from '../api/generated/helitrack';
import type { AccessView, EmergencyNotice } from '../api/generated/model';
import { reloadPage } from '../shared/reloadPage';
import { AccessContext } from './access';
import { EmergencyAccessBar } from './EmergencyAccessBar';

vi.mock('../api/generated/helitrack');
vi.mock('../shared/reloadPage');

const headers = new Headers();
const OBSERVER: AccessView = {
  userName: 'obs-1',
  role: 'OBSERVER',
  permissions: ['SEE_PICTURE', 'SEE_FEEDS', 'USE_EMERGENCY_ACCESS'],
  emergencyRole: 'OPERATOR',
  emergencyAccess: null,
};
const notice = (userName: string): EmergencyNotice => ({
  number: 7,
  userName,
  role: 'OBSERVER',
  workingAs: 'OPERATOR',
  endsAt: '2027-01-02T10:30:00Z',
});
const active = (...data: EmergencyNotice[]) =>
  vi.mocked(api.activeEmergencyAccess).mockResolvedValue({ status: 200, data, headers });

async function show(view: Partial<AccessView> = {}) {
  render(
    <AccessContext.Provider value={{ view: { ...OBSERVER, ...view }, failed: false }}>
      <EmergencyAccessBar />
    </AccessContext.Provider>
  );
  await act(async () => {});
}

describe('EmergencyAccessBar (3.6.5)', () => {
  beforeEach(() => {
    vi.useFakeTimers();
    active();
  });
  afterEach(() => {
    cleanup();
    vi.useRealTimers();
    vi.resetAllMocks();
  });

  it('starts with a reason and a time, and loads the page again', async () => {
    await show();
    fireEvent.click(screen.getByRole('button', { name: 'Emergency access…' }));
    fireEvent.change(screen.getByLabelText(/What has happened/), {
      target: { value: 'Operator is ill' },
    });
    fireEvent.change(screen.getByLabelText('For how long?'), { target: { value: '15' } });
    vi.mocked(api.startEmergencyAccess).mockResolvedValueOnce({
      status: 503,
      data: { detail: 'It could not be recorded' } as never,
      headers,
    });
    const form = screen.getByRole('form', { name: 'Emergency access' });
    await act(async () => void fireEvent.submit(form));
    expect(screen.getByRole('alert').textContent).toContain('could not be recorded');
    expect(reloadPage).not.toHaveBeenCalled();

    vi.mocked(api.startEmergencyAccess).mockResolvedValueOnce({
      status: 204,
      data: undefined,
      headers,
    });
    await act(async () => void fireEvent.submit(form));
    expect(api.startEmergencyAccess).toHaveBeenLastCalledWith({
      reason: 'Operator is ill',
      minutes: 15,
    });
    expect(reloadPage).toHaveBeenCalledTimes(1);
    expect(api.activeEmergencyAccess).not.toHaveBeenCalled();
  });

  it('keeps nothing of the higher role on the screen when the time is over', async () => {
    await show({ emergencyAccess: { endsAt: '2027-01-02T10:30:00Z', secondsLeft: 90 } });
    expect(screen.getByText(/you work as operator until\s10:30Z/)).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Emergency access…' })).toBeNull();
    await act(() => vi.advanceTimersByTimeAsync(89_999));
    expect(reloadPage).not.toHaveBeenCalled();
    await act(() => vi.advanceTimersByTimeAsync(1));
    expect(reloadPage).toHaveBeenCalledTimes(1);
  });

  it('ends early, and says so if the server did not answer', async () => {
    await show({ emergencyAccess: { endsAt: '2027-01-02T10:30:00Z', secondsLeft: 90 } });
    const end = screen.getByRole('button', { name: 'End it now' });
    vi.mocked(api.endEmergencyAccess).mockRejectedValueOnce(new Error('down'));
    await act(async () => void fireEvent.click(end));
    expect(screen.getByText(/It may still go on/)).toBeTruthy();
    expect(reloadPage).not.toHaveBeenCalled();
    vi.mocked(api.endEmergencyAccess).mockResolvedValueOnce({
      status: 204,
      data: undefined,
      headers,
    });
    await act(async () => void fireEvent.click(end));
    expect(reloadPage).toHaveBeenCalledTimes(1);
  });

  it('tells colleagues within seconds, and keeps it while the server is away', async () => {
    await show({ userName: 'sup-1', emergencyRole: null, permissions: ['SEE_RECORDS'] });
    expect(screen.queryByRole('button')).toBeNull();
    expect(screen.queryByText(/works as/)).toBeNull();
    active(notice('obs-1'), { ...notice('sup-1'), number: 8 });
    await act(() => vi.advanceTimersByTimeAsync(5_000));
    expect(screen.getAllByText(/works as/).map((each) => each.textContent)).toEqual([
      '[!] Emergency access: obs-1 (observer) works as operator until 10:30Z',
    ]);
    vi.mocked(api.activeEmergencyAccess).mockRejectedValueOnce(new Error('down'));
    await act(() => vi.advanceTimersByTimeAsync(5_000));
    expect(screen.getByText(/works as/)).toBeTruthy();
    active();
    await act(() => vi.advanceTimersByTimeAsync(5_000));
    expect(screen.queryByText(/works as/)).toBeNull();
  });
});
