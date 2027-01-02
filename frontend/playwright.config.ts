import { defineConfig } from '@playwright/test';
import { existsSync } from 'node:fs';

const SYSTEM_CHROME = '/usr/bin/google-chrome';

export default defineConfig({
  testDir: './e2e',
  timeout: 30_000,
  retries: 0,
  projects: [
    { name: 'sign-in', testMatch: 'sign-in.setup.ts' },
    {
      name: 'console',
      dependencies: ['sign-in'],
      use: { storageState: 'test-results/signed-in.json' },
    },
  ],
  use: {
    baseURL: process.env.E2E_BASE_URL ?? 'http://127.0.0.1:5173',
    headless: true,
    launchOptions: {
      executablePath: existsSync(SYSTEM_CHROME) ? SYSTEM_CHROME : undefined,
      args: [
        '--no-sandbox',
        '--use-gl=angle',
        '--use-angle=swiftshader',
        '--enable-unsafe-swiftshader',
      ],
    },
  },
});
