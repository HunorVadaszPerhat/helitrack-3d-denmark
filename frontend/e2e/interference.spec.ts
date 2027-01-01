import { expect, test } from '@playwright/test';

/** The clean default scenarios must not raise a mark in the running system (Sub-Task 3.3.4). */
test('the interference monitor runs and marks nothing in clean traffic', async ({
  page,
  request,
}) => {
  await expect
    .poll(async () => (await (await request.get('/api/v1/interference')).json()).evaluatedAt)
    .not.toBeNull();

  const answer = page.waitForResponse('**/api/v1/interference');
  await page.goto('/globe');
  expect((await (await answer).json()).areas).toEqual([]);
  await expect(page.getByRole('list', { name: 'Active tracks on globe' })).toContainText('SIM');
  await expect(page.getByText('Interference monitor not available')).toHaveCount(0);
  await expect(page.getByRole('list', { name: 'Suspected interference' })).toHaveCount(0);
});
