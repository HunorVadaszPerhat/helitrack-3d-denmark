import react from '@vitejs/plugin-react';
import { cpSync, existsSync, mkdirSync, readFileSync, statSync } from 'node:fs';
import { dirname, extname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { defineConfig, type Plugin } from 'vite';

const CONFIG_DIR = dirname(fileURLToPath(import.meta.url));
const CESIUM_BUILD_DIR = resolve(CONFIG_DIR, 'node_modules/cesium/Build/Cesium');
const CESIUM_ASSET_DIRS = ['Workers', 'ThirdParty', 'Assets', 'Widgets'] as const;

const MIME_TYPES: Record<string, string> = {
  '.js': 'application/javascript; charset=utf-8',
  '.mjs': 'application/javascript; charset=utf-8',
  '.wasm': 'application/wasm',
  '.css': 'text/css; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.xml': 'application/xml; charset=utf-8',
  '.png': 'image/png',
  '.jpg': 'image/jpeg',
  '.jpeg': 'image/jpeg',
  '.svg': 'image/svg+xml',
  '.glsl': 'text/plain; charset=utf-8',
};

/**
 * Serves Cesium static assets (Workers, ThirdParty, Assets, Widgets) from local /cesium/ in both
 * dev/preview servers and production dist/ builds—requiring zero CDN calls and zero Ion tokens
 * (Sub-Task 1.6.1).
 */
function cesiumLocalAssetsPlugin(): Plugin {
  return {
    name: 'helitrack-cesium-local-assets',
    configureServer(server) {
      server.middlewares.use('/cesium', (req, res, next) => {
        const cleanPath = (req.url ?? '').split('?')[0]?.replace(/^\/+/, '') ?? '';
        const target = resolve(CESIUM_BUILD_DIR, cleanPath);
        if (!target.startsWith(CESIUM_BUILD_DIR) || !existsSync(target) || statSync(target).isDirectory()) {
          next();
          return;
        }
        const mime = MIME_TYPES[extname(target).toLowerCase()] ?? 'application/octet-stream';
        res.setHeader('Content-Type', mime);
        res.end(readFileSync(target));
      });
    },
    closeBundle() {
      const distCesium = resolve(CONFIG_DIR, 'dist/cesium');
      mkdirSync(distCesium, { recursive: true });
      for (const dir of CESIUM_ASSET_DIRS) {
        cpSync(join(CESIUM_BUILD_DIR, dir), join(distCesium, dir), { recursive: true });
      }
    },
  };
}

/**
 * Vite 8 configuration for HeliTrack 3D Denmark (Sub-Tasks 1.5.3 & 1.6.1).
 */
export default defineConfig({
  plugins: [react(), cesiumLocalAssetsPlugin()],
  define: {
    CESIUM_BASE_URL: JSON.stringify('/cesium/'),
  },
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
