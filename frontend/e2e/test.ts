import { test as base, type APIRequestContext, type Page } from '@playwright/test';

/** What the browser gets when it exchanges the code or renews the token. */
export const tokenAnswer = (page: Page) =>
  page.waitForResponse((answer) => answer.url().endsWith('/protocol/openid-connect/token'));

/** Every test starts signed in, see sign-in.setup.ts. `api` asks the backend without a page. */
export const test = base.extend<{ api: APIRequestContext }>({
  api: async ({ context, playwright, baseURL }, use) => {
    const page = await context.newPage();
    const [answer] = await Promise.all([tokenAnswer(page), page.goto('/feeds')]);
    const { access_token } = await answer.json();
    await page.close();
    const api = await playwright.request.newContext({
      baseURL,
      extraHTTPHeaders: { Authorization: `Bearer ${access_token}` },
    });
    await use(api);
    await api.dispose();
  },
});

export { expect } from '@playwright/test';
