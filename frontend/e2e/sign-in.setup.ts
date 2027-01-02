import { test } from '@playwright/test';
import { User } from './user';

/** Signs in once for all other tests, with the real sign-in service (Sub-Task 3.6.1). */
test('the user e2e signs in for the first time', async ({ page }) => {
  const user = new User('e2e', 'operator');
  await page.goto('/');
  await user.signInForTheFirstTime(page);
  // The cookie of the sign-in service. The page itself stores nothing.
  await page.context().storageState({ path: 'test-results/signed-in.json' });
});
