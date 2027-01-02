import { expect, test, tokenAnswer } from './test';
import { User } from './user';

/** Sign-in with the real sign-in service, and deny by default (Sub-Task 3.6.1, HT-SEC-01). */

test('a sign-in from the first password to the sign-out, with several pages', async ({ browser, baseURL }) => {
  test.setTimeout(60_000); // Creates a real user
  const context = await browser.newContext({ baseURL, storageState: undefined });
  const page = await context.newPage();
  const asked: string[] = [];
  page.on('request', (request) => {
    if (new URL(request.url()).pathname.startsWith('/api')) asked.push(request.url());
  });
  await page.goto('/globe?x=1');
  await expect(page.getByRole('heading', { name: /Sign in/ })).toBeVisible();
  expect(asked).toEqual([]);

  const user = new User('e2e-sign-in', 'operator');
  await user.signInForTheFirstTime(page);
  await expect(page).toHaveURL(/\/globe\?x=1$/); // Where the user wanted to go

  // Each refresh token works once. The second round shows that each page uses its own new one.
  const pages = [await context.newPage(), await context.newPage()];
  for (const each of pages) {
    await each.clock.install();
    await each.goto('/feeds');
    await expect(each.getByText('Signed in as e2e-sign-in')).toBeVisible();
  }
  for (const each of [...pages, ...pages]) {
    const [answer] = await Promise.all([tokenAnswer(each), each.clock.fastForward('03:00')]);
    expect(answer.status()).toBe(200);
  }

  await page.getByRole('button', { name: 'Sign out' }).click();
  await expect(page.getByRole('heading', { name: /Sign in/ })).toBeVisible();
  for (const each of pages) {
    await each.clock.fastForward('03:00');
    await expect(each.getByRole('alert').filter({ hasText: 'You are signed out' })).toBeVisible();
    await expect(each).toHaveURL(/\/feeds$/);
  }

  await user.enterPassword(page);
  await page.locator('#otp').fill('000000');
  await page.getByRole('button', { name: 'Sign In' }).click();
  await expect(page.getByText('Invalid authenticator code.')).toBeVisible();
  await page.locator('#otp').fill(user.code(1));
  await page.getByRole('button', { name: 'Sign In' }).click();
  await expect(page.getByText('Signed in as e2e-sign-in')).toBeVisible();
  await context.close();
});

test('the sign-in service refuses every shortcut', async ({ playwright }) => {
  const service = await playwright.request.newContext();
  const path = 'http://127.0.0.1:8081/realms/helitrack/protocol/openid-connect';
  const password = await service.post(`${path}/token`, {
    form: { grant_type: 'password', client_id: 'helitrack-web', username: 'e2e', password: 'x' },
  });
  expect((await password.json()).error).toBe('unauthorized_client');

  const ask = async (change: Record<string, string>) => {
    const answer = await service.get(`${path}/auth`, {
      maxRedirects: 0,
      params: {
        client_id: 'helitrack-web',
        response_type: 'code',
        scope: 'openid',
        redirect_uri: 'http://127.0.0.1:5173/signed-in',
        code_challenge: 'E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM',
        code_challenge_method: 'S256',
        ...change,
      },
    });
    return `${answer.status()} ${answer.headers()['location'] ?? ''}`;
  };
  // This browser is signed in, so a correct request gets its code at once. The others get none.
  expect(await ask({})).toContain('code=');
  const error = expect.stringContaining('error=');
  expect(await ask({ code_challenge: '', code_challenge_method: '' })).toEqual(error); // No PKCE
  expect(await ask({ code_challenge_method: 'plain' })).toEqual(error);
  expect(await ask({ response_type: 'token' })).toEqual(error); // A token in the address
  expect(await ask({ redirect_uri: 'https://evil.example/' })).toBe('400 ');
  await service.dispose();
});

test('the browser stores no token, and the server needs one', async ({ page, playwright, baseURL }) => {
  const [answer] = await Promise.all([tokenAnswer(page), page.goto('/feeds')]);
  const { access_token, refresh_token, expires_in } = await answer.json();
  expect(expires_in).toBeLessThanOrEqual(300);
  await expect(page.getByText('Signed in as e2e')).toBeVisible();
  const stored = JSON.stringify(await page.context().storageState({ indexedDB: true }));
  const session = await page.evaluate(() => JSON.stringify(window.sessionStorage));
  for (const token of [access_token, refresh_token]) {
    expect(stored + session).not.toContain(token);
  }

  const stranger = await playwright.request.newContext({ baseURL });
  const refused = await stranger.get('/api/v1/tracks');
  expect(refused.status()).toBe(401);
  expect((await refused.json()).errorCode).toBe('HT_NOT_SIGNED_IN');
  const signedIn = await stranger.get('/api/v1/tracks', {
    headers: { Authorization: `Bearer ${access_token}` },
  });
  expect(signedIn.status()).toBe(200);
  await stranger.dispose();
});
