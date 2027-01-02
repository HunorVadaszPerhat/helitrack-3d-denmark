import { readFile } from 'node:fs/promises';
import { expect, test } from '@playwright/test';

/** An offshore flight from the plan to the arrival, with the real backend (Feature 3.5). */
test('a flight departs only with endurance and a number on board, then arrives', async ({
  page,
}) => {
  const callsign = `E2E${Date.now() % 100_000}`;
  const utc = (minutes: number) =>
    new Date(Date.now() + minutes * 60_000).toISOString().slice(0, 16).replace('T', ' ');

  await page.goto('/offshore');
  await page.getByLabel(/Operator/).fill('e2e');
  await page.getByRole('button', { name: 'New plan' }).click();
  const form = page.getByRole('form', { name: 'New flight plan' });
  await form.getByLabel('Callsign').fill(callsign);
  await form.getByLabel('Aircraft is').selectOption('SIMULATED');
  await form.getByLabel(/Planned departure/).fill(utc(0));
  await form.getByLabel(/^From/).selectOption('known:EKEB');
  await form.getByLabel('Name').fill('SIM-DECK');
  await form.getByLabel(/Latitude/).fill('56.0');
  await form.getByLabel(/Longitude/).fill('7.7');
  await form.getByLabel(/Minutes after/).fill('30');
  await form.getByRole('button', { name: 'File plan' }).click();

  const flight = page.getByRole('region', { name: `Flight ${callsign}` });
  await expect(flight).toContainText('Missing: endurance, number on board');
  await flight.getByRole('button', { name: 'Now' }).click();
  await expect(flight.getByRole('button', { name: 'Record take-off' })).toBeDisabled();

  // The button is a help. The rule is in the backend, and holds for everybody.
  const flights = await (await page.request.get('/api/v1/offshore-flights')).json();
  const { id } = flights.find((each: { callsign: string }) => each.callsign === callsign);
  const refused = await page.request.post(`/api/v1/offshore-flights/${id}/depart`, {
    data: { version: 1, at: new Date().toISOString(), operatorId: 'e2e' },
  });
  expect(refused.status()).toBe(409);
  expect((await refused.json()).detail).toContain('cannot depart without the endurance');

  await flight.getByRole('button', { name: 'Change plan' }).click();
  const change = page.getByRole('form', { name: `Plan of ${callsign}` });
  await change.getByLabel(/Endurance/).fill('120');
  await change.getByLabel(/Number on board/).fill('12');
  await change.getByRole('button', { name: 'Save changes' }).click();

  await flight.getByRole('button', { name: 'Now' }).click();
  await flight.getByRole('button', { name: 'Record take-off' }).click();
  await expect(flight).toContainText('ACTIVE');

  // 3.5.2: 30 minutes to the deck, so a call is expected 15 minutes after the take-off.
  const progress = flight.getByLabel('Progress');
  await expect(progress).toContainText(/in 1[45]:\d\d Operations normal/);
  await flight.getByLabel('What was heard').selectOption('RADAR_SERVICE_ON');
  await flight.getByRole('button', { name: 'Now' }).click();
  await flight.getByRole('button', { name: 'Record report' }).click();
  await expect(progress).toContainText(/in (29|30):\d\d Landing at SIM-DECK/);

  // 3.5.3: nobody answers, so the uncertainty phase starts, on every page and also after a reload.
  await flight.getByLabel('What was heard').selectOption('NO_CONTACT');
  await flight.getByRole('button', { name: 'Now' }).click();
  await flight.getByRole('button', { name: 'Record report' }).click();
  await page.goto('/feeds');
  const alarm = page
    .getByRole('region', { name: 'Offshore alerting' })
    .getByRole('listitem')
    .filter({ hasText: callsign });
  await expect(alarm).toContainText(`UNCERTAINTY (INCERFA) ${callsign} [SIMULATED] · 12 on board`);
  await page.getByLabel(/to acknowledge/).first().fill('e2e');
  await alarm.getByRole('button', { name: /Acknowledge/ }).click();
  await expect(alarm).toContainText('· Acknowledged');
  await page.goto('/offshore');

  await page.getByLabel(/Operator/).fill('e2e');
  await page.getByRole('button', { name: callsign, exact: true }).click();

  // 3.5.4: with the alarm comes a search area. A person drifts more slowly than a raft.
  const search = flight.getByRole('region', { name: 'Search area' });
  await expect(search).toContainText('reported at EKEB');
  await expect(search.getByRole('table').getByRole('row')).toHaveCount(5);
  await search.getByText('Enter wind, current').click();
  await search.getByLabel('Looking for').selectOption('PERSON_IN_WATER');
  await search.getByLabel('Towards (degrees)').fill('90');
  await search.getByLabel('Current speed (kt)').fill('0.5');
  await search.getByRole('button', { name: 'Record conditions' }).click();
  await expect(search).toContainText('towards 090° with 0.5 kt, entered by e2e');

  // 3.5.5: a pattern over this area, and the same pattern as a file for the crew.
  await search.getByRole('combobox', { name: 'Pattern' }).selectOption('EXPANDING_SQUARE');
  await search.getByLabel('Track spacing (NM)').fill('1');
  await search.getByRole('button', { name: 'Calculate pattern' }).click();
  const legs = search.getByRole('table', { name: 'Search legs' }).getByRole('row');
  await expect(legs.nth(1)).toContainText('1.00 NM');
  await expect(legs.nth(3)).toContainText(/right 90°.*2\.00 NM/);
  const downloading = page.waitForEvent('download');
  await search.getByRole('button', { name: 'Download GPX' }).click();
  const file = await downloading;
  expect(file.suggestedFilename()).toBe(`${callsign}-expanding-square-SIMULATED.gpx`);
  const gpx = await readFile(await file.path(), 'utf8');
  // The start, and the end of each leg. The first row of the table is its head.
  expect(gpx.match(/<rtept /g)).toHaveLength(await legs.count());

  await page.goto('/globe');
  await expect(page.getByRole('list', { name: 'Search areas' })).toContainText(
    `SEARCH AREA ${callsign} [SIMULATED] · 12 on board · Person in the water`
  );
  await page.goto('/offshore');

  await page.getByLabel(/Operator/).fill('e2e');
  await page.getByRole('button', { name: callsign, exact: true }).click();
  await flight.getByLabel('What was heard').selectOption('ARRIVAL');
  await flight.getByRole('button', { name: 'Now' }).click();
  await flight.getByRole('button', { name: 'Record arrival' }).click();
  await expect(flight).toContainText('ARRIVED');
  await expect(alarm).toHaveCount(0);

  // 3.5.6: all of it is in the log. The handover report is made from there, always the same.
  const shift = page.getByRole('region', { name: 'Log and handover' });
  const entry = (text: string | RegExp) =>
    shift.getByRole('row').filter({ hasText: callsign }).filter({ hasText: text }).first();
  await expect(entry('Plan filed: EKEB → SIM-DECK')).toContainText('number on board unknown');
  await expect(entry('UNCERTAINTY acknowledged')).toBeVisible();
  await expect(entry('Search: person in the water')).toContainText('current towards 090° 0.5 kt');
  await expect(entry('Arrived at SIM-DECK')).toContainText('UNCERTAINTY is over');

  await shift.getByLabel('Text of the note').fill(`Checked ${callsign} on the deck`);
  await shift.getByRole('button', { name: 'Write note' }).click();
  await expect(shift.getByRole('table')).toContainText(`Note: Checked ${callsign} on the deck`);
  await shift.getByLabel('Taken over by').fill(`next ${callsign}`);
  await shift.getByLabel('Remarks for the next shift').fill('Quiet');
  await shift.getByRole('button', { name: 'Hand over', exact: true }).click();
  const handover = shift.getByRole('listitem').filter({ hasText: `e2e → next ${callsign}` });
  await expect(shift.getByRole('table')).not.toContainText(callsign);
  const saving = page.waitForEvent('download');
  await handover.getByRole('link').click();
  const report = await saving;
  expect(report.suggestedFilename()).toMatch(/^shift-handover-\d+\.pdf$/);
  const pdf = await readFile(await report.path());
  expect(pdf.subarray(0, 5).toString()).toBe('%PDF-');
  const again = await page.request.get((await handover.getByRole('link').getAttribute('href'))!);
  expect(pdf.equals(await again.body())).toBe(true);
});
