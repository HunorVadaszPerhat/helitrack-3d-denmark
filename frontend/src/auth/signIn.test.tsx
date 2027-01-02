import { act, cleanup, fireEvent, render, screen } from '@testing-library/react';
import { ErrorResponse } from 'oidc-client-ts';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

const manager = {
  signinRedirect: vi.fn(),
  signinCallback: vi.fn(),
  signinSilent: vi.fn(),
  signoutRedirect: vi.fn(),
};
vi.mock('oidc-client-ts', async (original) => ({
  ...(await original<typeof import('oidc-client-ts')>()),
  UserManager: vi.fn(function () {
    return manager;
  }),
}));

const MINUTE = 60_000;
const requests: (string | null)[] = [];
let validToken: string;

/** Like the class of the library, as far as it is used here. */
function userWith(token: string, state?: unknown) {
  const end = Date.now() + 5 * MINUTE;
  return {
    access_token: token,
    id_token: 'id',
    profile: { preferred_username: 'op-7' },
    state,
    get expires_in() {
      return (end - Date.now()) / 1000;
    },
    get expired() {
      return Date.now() >= end;
    },
  };
}

async function signedIn(state: unknown = '/offshore?x=1') {
  window.history.replaceState(null, '', '/signed-in?code=abc&state=def');
  manager.signinCallback.mockResolvedValue(userWith('first', state));
  validToken = 'first';
  const auth = await import('./signIn');
  const bar = await import('./SignInBar');
  await expect(auth.startSignIn()).resolves.toBe(true);
  render(
    <>
      <bar.SignedInAs />
      <bar.SignInEnded />
    </>
  );
  return auth;
}

const pass = (ms: number) => act(() => vi.advanceTimersByTimeAsync(ms));
const text = () => document.body.textContent;

beforeEach(() => {
  vi.resetModules();
  vi.useFakeTimers();
  requests.length = 0;
  vi.stubGlobal('fetch', (url: string, init?: RequestInit) => {
    if (url === '/sign-in.json') {
      return Promise.resolve(Response.json({ authority: 'http://sign-in', clientId: 'web' }));
    }
    const authorization = new Headers(init?.headers).get('Authorization');
    requests.push(authorization);
    const ok = authorization === `Bearer ${validToken}`;
    return Promise.resolve(Response.json({ ok }, { status: ok ? 200 : 401 }));
  });
});
afterEach(() => {
  cleanup();
  vi.useRealTimers();
  vi.unstubAllGlobals();
  vi.resetAllMocks();
});

describe('Sign-in (3.6.1)', () => {
  it('sends the browser to the sign-in service and remembers the page', async () => {
    window.history.replaceState(null, '', '/globe?a=b');
    const { startSignIn } = await import('./signIn');
    await expect(startSignIn()).resolves.toBe(false);
    expect(manager.signinRedirect).toHaveBeenCalledWith({
      state: '/globe?a=b',
      redirectMethod: 'replace',
    });
  });

  it('comes back to the page, and keeps nothing in the browser', async () => {
    const { callApi } = await signedIn();
    expect(window.location.pathname + window.location.search).toBe('/offshore?x=1');
    expect(text()).toContain('Signed in as op-7');
    await expect(callApi('/api/x')).resolves.toMatchObject({ status: 200, data: { ok: true } });
    expect(requests).toEqual(['Bearer first']);
    expect(window.localStorage.length + window.sessionStorage.length).toBe(0);
  });

  it.each(['//evil.example/x', '/\\evil.example', 'https://evil.example', 7, null])(
    'never goes to another site after the sign-in: %s',
    async (state) => {
      await signedIn(state);
      expect(window.location.pathname).toBe('/');
    }
  );

  it('renews the token before it ends', async () => {
    const { callApi } = await signedIn();
    manager.signinSilent.mockResolvedValue(userWith('second'));
    await pass(3 * MINUTE - 1);
    expect(manager.signinSilent).not.toHaveBeenCalled();
    await pass(1);
    validToken = 'second';
    await callApi('/api/x');
    expect(requests).toEqual(['Bearer second']);
  });

  it('keeps trying while the sign-in service is away, and says when the picture is old', async () => {
    await signedIn();
    manager.signinSilent.mockRejectedValue(new TypeError('Failed to fetch'));
    await pass(5 * MINUTE - 1);
    expect(manager.signinSilent.mock.calls.length).toBeGreaterThan(20);
    expect(screen.getByRole('alert').textContent).toBe('');
    await pass(5_000);
    expect(screen.getByRole('alert').textContent).toContain('does not answer');

    manager.signinSilent.mockImplementation(() => Promise.resolve(userWith('second')));
    await pass(5_000);
    expect(screen.getByRole('alert').textContent).toBe('');
  });

  it('says that the sign-in has ended, and leaves the page only when asked', async () => {
    const { callApi } = await signedIn();
    manager.signinSilent.mockRejectedValue(new ErrorResponse({ error: 'invalid_grant' }));
    await pass(3 * MINUTE);
    expect(screen.getByRole('alert').textContent).toContain('You are signed out');
    expect(text()).not.toContain('Signed in as');
    expect(manager.signinRedirect).not.toHaveBeenCalled();

    // The server says it too, and nobody asks for a new token again and again.
    await expect(callApi('/api/x')).resolves.toMatchObject({ status: 401 });
    expect(requests).toEqual([null]);
    expect(manager.signinSilent).toHaveBeenCalledTimes(1);

    fireEvent.click(screen.getByRole('button', { name: 'Sign in' }));
    expect(manager.signinRedirect).toHaveBeenCalledWith(
      expect.objectContaining({ state: '/offshore?x=1' })
    );
  });

  it('renews once and sends a refused request again', async () => {
    const { callApi } = await signedIn();
    validToken = 'second';
    manager.signinSilent.mockImplementation(() => Promise.resolve(userWith('second')));
    const answers = await act(() => Promise.all([callApi('/api/x'), callApi('/api/y')]));
    expect(answers).toMatchObject([{ status: 200 }, { status: 200 }]);
    // The library lets a refresh token be used only once, so two requests share one renewal.
    expect(manager.signinSilent).toHaveBeenCalledTimes(1);

    validToken = 'none';
    await act(() => callApi('/api/x'));
    expect(screen.getByRole('alert').textContent).toContain('You are signed out');
  });

  it('signs out at the sign-in service', async () => {
    await signedIn();
    manager.signoutRedirect.mockRejectedValue(new TypeError('Failed to fetch'));
    fireEvent.click(screen.getByRole('button', { name: 'Sign out' }));
    await pass(0);
    expect(manager.signoutRedirect).toHaveBeenCalledWith({ id_token_hint: 'id' });
    expect(text()).toContain('Not signed out');
  });
});
