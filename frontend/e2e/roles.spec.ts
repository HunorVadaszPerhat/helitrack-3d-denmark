import { expect, test, tokenAnswer } from './test';
import { User } from './user';

/** Real users with different roles (Sub-Task 3.6.2, HT-SEC-01). */
test('a role limits the page and the server, and ends when it changes', async ({
  browser,
  playwright,
  baseURL,
}) => {
  test.setTimeout(60_000);
  const context = await browser.newContext({ baseURL, storageState: undefined });
  const page = await context.newPage();
  const user = new User('e2e-role', 'observer');
  await page.goto('/offshore');
  await user.signInForTheFirstTime(page);

  const [answer] = await Promise.all([tokenAnswer(page), page.reload()]);
  const { access_token } = await answer.json();
  await expect(page.getByText('Signed in as e2e-role (observer)')).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Offshore Flights' })).toBeVisible();
  await expect(page.getByRole('button', { name: 'New plan' })).toHaveCount(0);

  // Not only hidden in the page
  const server = await playwright.request.newContext({
    baseURL,
    extraHTTPHeaders: { Authorization: `Bearer ${access_token}` },
  });
  expect((await server.get('/api/v1/tracks')).status()).toBe(200);
  const refused = await server.post('/api/v1/offshore-log/notes', { data: { text: 'x' } });
  expect(refused.status()).toBe(403);
  expect((await refused.json()).errorCode).toBe('HT_NOT_ALLOWED');
  await server.dispose();

  user.changeRole('administrator');
  await page.reload();
  await user.enterPassword(page);
  await page.locator('#otp').fill(user.code(1));
  await page.getByRole('button', { name: 'Sign In' }).click();
  await expect(page.getByText('Signed in as e2e-role (administrator)')).toBeVisible();
  await expect(page).toHaveURL(/\/feeds$/);
  await expect(page.getByRole('navigation').getByRole('link')).toHaveText(['Feed Status']);
  await expect(page.getByRole('region', { name: 'Offshore alerting' })).toHaveCount(0);
  await context.close();
});

test('an operator works on flights, but does not approve exceptions', async ({ page, api }) => {
  await page.goto('/offshore');
  await expect(page.getByRole('button', { name: 'New plan' })).toBeVisible();
  const refused = await api.post('/api/v1/airspace/activations/manual', { data: {} });
  expect(refused.status()).toBe(403);
});
