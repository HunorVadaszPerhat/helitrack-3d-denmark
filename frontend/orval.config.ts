import { defineConfig } from 'orval';

export default defineConfig({
  helitrack: {
    input: {
      target: '../docs/api/openapi.yaml',
    },
    output: {
      mode: 'split',
      target: './src/api/generated/helitrack.ts',
      schemas: './src/api/generated/model',
      client: 'fetch',
      clean: true,
      prettier: false,
      // Adds the access token (Sub-Task 3.6.1).
      override: { mutator: { path: './src/auth/signIn.ts', name: 'callApi' } },
    },
  },
});
