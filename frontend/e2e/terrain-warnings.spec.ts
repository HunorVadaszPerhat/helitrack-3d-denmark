import { expect, test } from '@playwright/test';

/** HT-TWS-03, and no false safety: without terrain the running system says that it is off (3.4.3). */
test('every page says that terrain warnings are advisory, and whether they work', async ({
  page,
}) => {
  for (const path of ['/traffic', '/globe', '/feeds']) {
    await page.goto(path);
    const bar = page.getByRole('region', { name: 'Terrain warnings' });
    await expect(bar).toContainText('Advisory only, not for navigation');
    await expect(bar).toContainText('[OFF] No terrain is loaded; only wind turbines are checked');
    await expect(bar).not.toContainText('not available');
  }
});
