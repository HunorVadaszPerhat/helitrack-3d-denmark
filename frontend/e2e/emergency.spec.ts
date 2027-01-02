import { expect, test } from './test';
import { User } from './user';

/** With the real sign-in, database and clock (Sub-Task 3.6.5, HT-SEC-01, HT-SEC-02). */
test('an observer helps out as operator, colleagues see it, and an auditor reviews it', async ({
  browser,
  page,
  baseURL,
}) => {
  test.setTimeout(90_000);
  const reason = `Operator is ill, test ${Date.now()}`;
  const signedIn = async (user: User) => {
    const other = await (await browser.newContext({ baseURL, storageState: undefined })).newPage();
    await other.goto('/');
    await user.signInForTheFirstTime(other);
    return other;
  };
  await page.goto('/traffic');
  const observing = await signedIn(new User('e2e-emergency', 'observer'));
  await observing.goto('/offshore');
  await expect(observing.getByRole('region', { name: 'Offshore alerting' })).toBeVisible();
  await expect(observing.getByText('Log and handover')).toHaveCount(0);

  await observing.getByRole('button', { name: 'Emergency access…' }).click();
  await observing.getByLabel(/What has happened/).fill(reason);
  await observing.getByLabel('For how long?').selectOption('15 minutes');
  await observing.getByRole('button', { name: 'Start as operator' }).click();
  await expect(observing.getByText(/you work as operator until \d\d:\d\dZ/)).toBeVisible();
  await expect(observing.getByText('Log and handover')).toBeVisible();

  const notice = page.getByText(/e2e-emergency \(observer\) works as operator until/);
  await expect(notice).toBeVisible();
  await expect(page.getByText(reason)).toHaveCount(0);

  const auditing = await signedIn(new User('e2e-reviewer', 'auditor'));
  await auditing.goto('/audit');
  const entry = auditing.getByRole('listitem').filter({ hasText: reason });
  await expect(entry.getByText(/It still goes on/)).toBeVisible();

  await observing.getByRole('button', { name: 'End it now' }).click();
  await expect(observing.getByRole('button', { name: 'Emergency access…' })).toBeVisible();
  await expect(observing.getByText('Log and handover')).toHaveCount(0);
  await expect(notice).toHaveCount(0);

  await auditing.reload();
  await entry.getByRole('button', { name: /Show what/ }).click();
  await expect(
    auditing.getByRole('row', { name: /observer as operator .*VIEW GET \/api\/v1\/offshore-log/ })
  ).not.toHaveCount(0);
  await entry.getByLabel('Yes').check();
  await entry.getByRole('textbox').fill('The duty list says the same');
  await entry.getByRole('button', { name: 'Save review' }).click();
  await auditing.getByText('Last reviewed').click();
  await expect(entry.getByText(/\[OK\] Justified/)).toBeVisible();

  await observing.context().close();
  await auditing.context().close();
});
