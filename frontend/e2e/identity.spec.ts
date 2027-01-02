import { expect, test } from '@playwright/test';

/** Identity and symbols against the real backend and database (Sub-Task 3.3.3). */

test('an operator sets an identity with a reason and finds it in the record', async ({ page }) => {
  await page.goto('/traffic');
  const firstRow = page.locator('tbody tr').first();
  await expect(firstRow).toContainText('SIM', { timeout: 10_000 });
  await firstRow.click();

  const panel = page.getByRole('region', { name: 'Identity' });
  await panel.getByLabel('New identity').selectOption('SUSPECT');
  await panel.getByLabel(/Reason/).fill('E2E: does not answer');
  await panel.getByLabel(/Operator/).fill('e2e');
  await panel.getByRole('button', { name: 'Set identity' }).click();

  await expect(panel).toContainText('Set by e2e: E2E: does not answer');
  await expect(page.locator('tr[aria-selected=true]')).toContainText('SUSPECT');
  await panel.getByText(/Recorded changes/).click();
  await expect(panel.getByRole('listitem').first()).toContainText('SUSPECT, Set by e2e');

  await panel.getByLabel(/Reason/).fill('E2E: answered');
  await panel.getByRole('button', { name: 'Let rules decide' }).click();
  await expect(panel).toContainText('Set by rule, released by e2e');
});

test('the data age is in view without scrolling the list (HT-HMI-01)', async ({ page }) => {
  await page.goto('/traffic');
  await expect(page.locator('tbody .ht-identity img').first()).toBeVisible({ timeout: 10_000 });
  const hidden = await page
    .locator('.ht-table-wrap')
    .evaluate((wrap) => wrap.scrollWidth - wrap.clientWidth);
  expect(hidden).toBe(0);
});

// Browser zoom gives a page fewer CSS pixels and more device pixels for each of them.
for (const zoom of [1, 2]) {
  test.describe(`at ${zoom * 100}% zoom`, () => {
    test.use({
      viewport: { width: 1280 / zoom, height: 900 / zoom },
      deviceScaleFactor: zoom,
    });

    test('symbols are large enough in the list, and the globe draws every device pixel', async ({
      page,
    }) => {
      await page.goto('/traffic');
      const symbol = page.locator('tbody .ht-identity img').first();
      await expect(symbol).toBeVisible({ timeout: 10_000 });
      const box = (await symbol.boundingBox())!;
      expect(Math.min(box.width, box.height)).toBeGreaterThanOrEqual(32);

      await page.goto('/globe');
      const canvas = page.locator('.ht-globe-frame canvas').first();
      await expect(canvas).toBeVisible({ timeout: 10_000 });
      // Without a graphics card, each picture at 200% takes seconds, and the page is busy meanwhile.
      await expect
        .poll(() => canvas.evaluate((c: HTMLCanvasElement) => c.width / c.clientWidth), {
          timeout: 15_000,
        })
        .toBeCloseTo(zoom, 1);
    });
  });
}
