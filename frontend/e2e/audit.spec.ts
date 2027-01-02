import { expect, test, tokenAnswer } from './test';
import { User } from './user';

/** With the real database roles and the real key (Sub-Task 3.6.4, HT-SEC-02, HT-SEC-03). */
test('an auditor sees who looked at the picture, and that the records are intact', async ({
  browser,
  playwright,
  page,
  baseURL,
}) => {
  test.setTimeout(60_000);
  await page.goto('/traffic');
  const operator = (await page.getByText(/Signed in as/).innerText()).match(/as (\S+)/)![1]!;
  await expect(page.getByRole('row', { name: /SIMSAR1/ })).toBeVisible();

  const context = await browser.newContext({ baseURL, storageState: undefined });
  const auditing = await context.newPage();
  const auditor = new User('e2e-auditor', 'auditor');
  await auditing.goto('/audit');
  await auditor.signInForTheFirstTime(auditing);
  const [answer] = await Promise.all([tokenAnswer(auditing), auditing.reload()]);
  await expect(auditing.getByText(/\[OK\] Nobody has changed or deleted a record/)).toBeVisible();
  await expect(auditing.getByRole('link', { name: 'Audit' })).toBeVisible();

  await auditing.getByLabel('User name').fill(operator);
  await auditing.getByRole('button', { name: 'Show newest' }).click();
  await expect(
    auditing.getByRole('row', { name: new RegExp(`${operator} \\(operator\\).*VIEW GET /api/v1/`) })
  ).not.toHaveCount(0);

  // What the auditor does is recorded, too.
  const { access_token } = await answer.json();
  const server = await playwright.request.newContext({
    baseURL,
    extraHTTPHeaders: { Authorization: `Bearer ${access_token}` },
  });
  const own = await (await server.get('/api/v1/audit?userName=e2e-auditor')).json();
  expect(own.records[0].target).toBe('GET /api/v1/audit?userName=e2e-auditor');
  await server.dispose();
  await context.close();
});
