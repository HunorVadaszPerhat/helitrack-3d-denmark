import { expect, test } from '@playwright/test';

/**
 * HT-TWS-03, and no false safety: without terrain the running system says what it does not check
 * (3.4.3, 3.4.4).
 */
test('every page says that terrain warnings are advisory, and whether they work', async ({
  page,
}) => {
  for (const path of ['/traffic', '/globe', '/feeds']) {
    await page.goto(path);
    const bar = page.getByRole('region', { name: 'Terrain warnings' });
    await expect(bar).toContainText('Advisory only, not for navigation');
    await expect(bar).toContainText('[NORTH SEA ONLY] No terrain is loaded');
    await expect(bar).not.toContainText('not available');
  }
});
