import { act, cleanup, render, screen } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import * as api from '../api/generated/helitrack';
import type { Permission, Role } from '../api/generated/model';
import { App } from '../app/App';

vi.mock('../api/generated/helitrack');
vi.mock('../features/globe/GlobePage', () => ({ default: () => null }));

const headers = new Headers();

beforeEach(() => {
  vi.useFakeTimers();
  // The server says nothing about all the rest.
  for (const ask of Object.values(api)) {
    vi.mocked(ask as () => Promise<unknown>).mockReturnValue(new Promise(() => {}));
  }
  vi.stubGlobal('fetch', vi.fn(() => new Promise(() => {})));
});
afterEach(() => {
  cleanup();
  vi.useRealTimers();
  vi.unstubAllGlobals();
  vi.resetAllMocks();
});

const answerWith = (role: Role | null, permissions: Permission[]) =>
  vi.mocked(api.access).mockResolvedValue({
    status: 200,
    data: { userName: 'op-7', role, permissions, emergencyRole: null, emergencyAccess: null },
    headers,
  });

async function open(path: string) {
  window.history.replaceState(null, '', path);
  render(<App />);
  await act(async () => {});
}

const views = () => screen.queryAllByRole('link').map((link) => link.textContent);
const asked = () =>
  Object.entries(api)
    .filter(([, ask]) => vi.mocked(ask as () => unknown).mock.calls.length > 0)
    .map(([name]) => name)
    .sort();

describe('What a role sees (3.6.2)', () => {
  it('shows an observer the picture, and nothing to change or to read about colleagues', async () => {
    answerWith('OBSERVER', ['SEE_PICTURE', 'SEE_FEEDS']);
    await open('/offshore');
    expect(views()).toEqual([
      'Skip to main content',
      'Traffic',
      '3D Globe',
      'Offshore',
      'Feed Status',
    ]);
    expect(screen.getByRole('region', { name: 'Offshore alerting' })).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'New plan' })).toBeNull();
    expect(screen.queryByText('Log and handover')).toBeNull();
    expect(api.offshoreLog).not.toHaveBeenCalled();
  });

  it('shows an auditor only the records and who saw them, and asks for nothing else', async () => {
    answerWith('AUDITOR', ['SEE_RECORDS', 'SEE_AUDIT']);
    await open('/globe');
    expect(window.location.pathname).toBe('/offshore');
    expect(views()).toEqual(['Skip to main content', 'Offshore', 'Audit']);
    expect(screen.getByText('Log and handover')).toBeTruthy();
    expect(asked()).toEqual(['access', 'activeEmergencyAccess', 'offshoreLog']);
  });

  it('shows an administrator the system, and asks for no aircraft', async () => {
    answerWith('ADMINISTRATOR', ['SEE_FEEDS', 'RUN_SYSTEM']);
    await open('/');
    expect(window.location.pathname).toBe('/feeds');
    expect(views()).toEqual(['Skip to main content', 'Feed Status']);
    expect(asked()).toEqual(['access', 'feedStatuses']);
    expect(vi.mocked(fetch).mock.calls.map(([path]) => path)).toEqual([
      '/api/v1/diagnostics/pipeline-metrics',
    ]);
  });

  it('tells somebody without a role what to do', async () => {
    answerWith(null, []);
    await open('/traffic');
    expect(screen.getByText(/op-7 has no role here/)).toBeTruthy();
    expect(asked()).toEqual(['access']);
  });

  it('shows nothing until the server has answered, and keeps trying', async () => {
    vi.mocked(api.access).mockRejectedValue(new Error('down'));
    await open('/traffic');
    expect(screen.getByText(/no pages and no alarms/)).toBeTruthy();
    expect(asked()).toEqual(['access']);
    answerWith('OBSERVER', ['SEE_PICTURE', 'SEE_FEEDS']);
    await act(() => vi.advanceTimersByTimeAsync(5000));
    expect(screen.queryByText(/no pages and no alarms/)).toBeNull();
    expect(screen.getByRole('link', { name: 'Traffic' })).toBeTruthy();
  });
});
