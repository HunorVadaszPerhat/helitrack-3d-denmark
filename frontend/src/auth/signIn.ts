import {
  ErrorResponse,
  InMemoryWebStorage,
  UserManager,
  WebStorageStateStore,
  type User,
} from 'oidc-client-ts';
import { useSyncExternalStore } from 'react';

/** Registered in infra/keycloak/helitrack-realm.json. */
const CALLBACK_PATH = '/signed-in';

/** An access token lasts 5 minutes, so there is time for many attempts to renew it. */
const RENEW_BEFORE_END_S = 120;
const RETRY_MS = 5_000;
const ANSWER_WITHIN_S = 5;

/**
 * INTERRUPTED: there is no valid token now, but the next attempt may bring one. ENDED: only the
 * operator can go on, by signing in again.
 */
export type SignInState = 'ACTIVE' | 'INTERRUPTED' | 'ENDED';

export interface SignIn {
  name: string;
  state: SignInState;
}

let manager: UserManager | undefined;
let user: User | undefined;
let current: SignIn = { name: '', state: 'ENDED' };
let timer: number | undefined;
let renewing: Promise<void> | undefined;
const listeners = new Set<() => void>();

function set(next: SignIn) {
  if (next.name === current.name && next.state === current.state) return;
  current = next;
  listeners.forEach((listener) => listener());
}

/**
 * Signs in with OpenID Connect and PKCE (Sub-Task 3.6.1). The tokens stay in memory: nothing that
 * is stored in the browser gives access to the API. After a page is loaded again, the sign-in
 * service still knows the browser and sends it back at once.
 *
 * @returns false if the browser is on its way to the sign-in service
 */
export async function startSignIn(): Promise<boolean> {
  const answer = await fetch('/sign-in.json');
  const { authority, clientId } = (await answer.json()) as { authority: string; clientId: string };
  manager = new UserManager({
    authority,
    client_id: clientId,
    redirect_uri: window.location.origin + CALLBACK_PATH,
    post_logout_redirect_uri: window.location.origin + '/',
    scope: 'openid',
    automaticSilentRenew: false,
    requestTimeoutInSeconds: ANSWER_WITHIN_S,
    userStore: new WebStorageStateStore({ store: new InMemoryWebStorage() }),
    // Only for the seconds until the browser comes back: the secret of PKCE.
    stateStore: new WebStorageStateStore({ store: window.sessionStorage }),
  });

  if (window.location.pathname !== CALLBACK_PATH) {
    await signInAgain();
    return false;
  }
  const query = window.location.search;
  // The code works only once, so it must not be used again when the page is loaded again.
  window.history.replaceState(null, '', '/');
  const signedIn = await manager.signinCallback(window.location.origin + CALLBACK_PATH + query);
  if (!signedIn) throw new Error('The sign-in service sent no token');
  window.history.replaceState(null, '', returnPath(signedIn.state));
  accept(signedIn);
  return true;
}

/** Leaves the page, and comes back to the same one. */
export async function signInAgain(): Promise<void> {
  const { pathname, search } = window.location;
  await manager?.signinRedirect({ state: pathname + search, redirectMethod: 'replace' });
}

/** Ends the sign-in for all tabs of this browser. */
export async function signOut(): Promise<void> {
  await manager?.signoutRedirect({ id_token_hint: user?.id_token });
}

/** Only a path of this page, whatever somebody has put into the state. */
function returnPath(state: unknown): string {
  return typeof state === 'string' && /^\/(?![/\\])/.test(state) ? state : '/';
}

function accept(next: User) {
  user = next;
  set({ name: next.profile.preferred_username ?? '', state: 'ACTIVE' });
  window.clearTimeout(timer);
  timer = window.setTimeout(
    () => void renew(),
    Math.max((next.expires_in ?? 0) - RENEW_BEFORE_END_S, 1) * 1000
  );
}

function end() {
  user = undefined;
  window.clearTimeout(timer);
  set({ ...current, state: 'ENDED' });
}

/** Never fails. Afterwards there is a new token, or the state says why not. */
function renew(): Promise<void> {
  renewing ??= tryToRenew().finally(() => {
    renewing = undefined;
  });
  return renewing;
}

async function tryToRenew(): Promise<void> {
  try {
    const next = await manager?.signinSilent();
    if (next) accept(next);
    else end();
  } catch (error) {
    if (error instanceof ErrorResponse) {
      // The sign-in service has answered, and its answer is no.
      end();
      return;
    }
    if (user?.expired) set({ ...current, state: 'INTERRUPTED' });
    window.clearTimeout(timer);
    timer = window.setTimeout(() => void renew(), RETRY_MS);
  }
}

/** Like fetch, with the access token. Every request to the API has to go through here. */
export async function fetchFromApi(path: string, init: RequestInit = {}): Promise<Response> {
  const send = () => {
    const headers = new Headers(init.headers);
    if (user) headers.set('Authorization', `Bearer ${user.access_token}`);
    return fetch(path, { ...init, headers });
  };
  // For example after the computer has slept
  if (user?.expired) await renew();
  const answer = await send();
  if (answer.status !== 401 || !user) return answer;

  // It was refused before anything was done, so it can be sent again.
  await renew();
  const second = await send();
  if (second.status === 401) end();
  return second;
}

/** What the generated client calls, see orval.config.ts. */
export async function callApi<T>(path: string, init?: RequestInit): Promise<T> {
  const answer = await fetchFromApi(path, init);
  const { status, headers } = answer;
  if (headers.get('Content-Type') === 'application/pdf') {
    return { data: await answer.blob(), status, headers } as T;
  }
  const text = await answer.text();
  return { data: text === '' ? undefined : JSON.parse(text), status, headers } as T;
}

export function useSignIn(): SignIn {
  return useSyncExternalStore(
    (listener) => {
      listeners.add(listener);
      return () => listeners.delete(listener);
    },
    () => current
  );
}
