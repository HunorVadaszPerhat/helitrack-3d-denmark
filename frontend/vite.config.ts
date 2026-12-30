import react from '@vitejs/plugin-react';
import { defineConfig } from 'vite';

/**
 * Vite 8 configuration for HeliTrack 3D Denmark (Sub-Task 1.5.3).
 *
 * Localhost-only dev server proxying /api to the Spring Boot backend on 127.0.0.1:8080.
 * CesiumJS/Resium will be added inside the lazy-loaded globe feature chunk in Sub-Task 1.6.1 so
 * the initial startup bundle remains strictly under 250 kB compressed.
 */
export default defineConfig({
  plugins: [react()],
  server: {
    host: '127.0.0.1',
    port: 5173,
    proxy: {
      '/api': {
        target: 'http://127.0.0.1:8080',
        changeOrigin: false,
      },
    },
  },
  build: {
    target: 'es2023',
    sourcemap: false,
    manifest: true,
  },
});
