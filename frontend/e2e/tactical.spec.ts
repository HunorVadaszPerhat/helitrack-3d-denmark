import { connect } from 'node:net';
import { expect, test } from '@playwright/test';

test('by default no track leaves the running system (3.3.5, HT-RAP-03)', async ({ page }) => {
  await page.goto('/feeds');
  const panel = page.getByRole('region', { name: 'Tactical exchange' });
  await expect(panel).toContainText('[OFF] No track leaves HeliTrack.');

  const answer = await new Promise((resolve) => {
    const socket = connect(8087, '127.0.0.1');
    socket.on('connect', () => resolve('connected'));
    socket.on('error', (error: NodeJS.ErrnoException) => resolve(error.code));
  });
  expect(answer).toBe('ECONNREFUSED');
});
