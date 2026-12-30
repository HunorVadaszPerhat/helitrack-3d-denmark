import { expect, test } from '@playwright/test';

/**
 * End-to-end verification of Sub-Task 1.7.5 (Gate G1):
 * Drives the real Spring Boot simulator backend, Traffic REST API, and React + CesiumJS 3D globe
 * together and proves a simulated callsign appears on the globe within 10 s of its first report.
 */
test('simulated callsign appears on the 3D globe within 10 s of its first report (1.7.5)', async ({
  page,
  request,
}) => {
  const forbiddenCloudRequests: string[] = [];
  page.on('request', (req) => {
    if (/ion\.cesium\.com|api\.cesium\.com/i.test(req.url())) {
      forbiddenCloudRequests.push(req.url());
    }
  });

  // 1. Wait for the first simulated report from the real backend Traffic API.
  let firstCallsign = '';
  const firstReportDeadline = Date.now() + 10_000;
  while (Date.now() < firstReportDeadline) {
    const res = await request.get('/api/v1/tracks?provenance=SIMULATED');
    if (res.ok()) {
      const body = await res.json();
      if (body.totalCount > 0 && body.tracks[0]?.callsign) {
        firstCallsign = body.tracks[0].callsign;
        break;
      }
    }
    await page.waitForTimeout(250);
  }
  expect(firstCallsign, 'Expected simulated SIM* callsign from /api/v1/tracks').toMatch(/^SIM/);

  // 2. Measure time from first report to the simulated callsign appearing on the 3D globe.
  const t0 = Date.now();
  await page.goto('/globe');

  await expect(page.locator('.ht-globe-frame canvas').first()).toBeVisible({ timeout: 10_000 });
  const globeTrackList = page.getByRole('list', { name: 'Active tracks on globe' });
  await expect(globeTrackList).toContainText(firstCallsign, { timeout: 10_000 });
  await expect(globeTrackList).toContainText('[SIMULATED]', { timeout: 10_000 });

  const elapsedMs = Date.now() - t0;
  console.info(
    `[1.7.5 E2E] Simulated callsign ${firstCallsign} appeared on 3D globe in ${elapsedMs} ms (limit <= 10,000 ms)`
  );
  expect(elapsedMs).toBeLessThanOrEqual(10_000);

  // 3. Keyboard shortcut '3' jumps the globe camera preset to Esbjerg (EKEB).
  await page.keyboard.press('3');
  await expect(page.getByText(/Camera:.*Esbjerg \(EKEB\)/)).toBeVisible();

  // 4. Verify zero Cesium Ion cloud calls were attempted.
  expect(forbiddenCloudRequests).toEqual([]);

  // 5. Also verify /traffic displays the same simulated callsign with source and data age.
  await page.goto('/traffic');
  await expect(page.locator('tbody')).toContainText(firstCallsign, { timeout: 10_000 });
  await expect(page.locator('tbody')).toContainText('SIMULATED');
  await expect(page.locator('tbody')).toContainText('helitrack-simulator');
});
