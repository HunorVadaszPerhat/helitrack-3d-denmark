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
    },
  },
});
