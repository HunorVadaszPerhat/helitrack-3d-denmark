import { cleanup, render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router';
import { afterEach, expect, it, vi } from 'vitest';
import type { Permission } from '../api/generated/model';
import { allow, AS_OPERATOR } from '../auth/testAccess';
import { AppShell } from './AppShell';

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});

it('3.6.3: says that there may be more, to everybody who would not see it', () => {
  vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new Error('offline')));
  const notice = (permissions: Permission[]) => {
    cleanup();
    render(
      <MemoryRouter>
        <AppShell>page</AppShell>
      </MemoryRouter>,
      allow(permissions)
    );
    return screen.queryByText(/You see open data only. There may be more aircraft/) !== null;
  };
  expect(notice(['SEE_PICTURE', 'SEE_FEEDS'])).toBe(true);
  expect(notice(AS_OPERATOR)).toBe(false);
  // These have no pages with aircraft.
  expect(notice(['SEE_FEEDS', 'RUN_SYSTEM'])).toBe(false);
});
