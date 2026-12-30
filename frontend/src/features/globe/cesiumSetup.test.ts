import { readFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';
import {
  BUNDLED_LOCAL_TMS_URL,
  DEFAULT_LOCAL_XYZ_TEMPLATE,
  resolveImageryConfig,
} from './imageryConfig';

const __dirname = dirname(fileURLToPath(import.meta.url));

describe('CesiumJS & Resium local offline setup (1.6.1)', () => {
  it('defaults to 100% local bundled imagery with zero third-party URLs', () => {
    const config = resolveImageryConfig({});
    expect(config.mode).toBe('bundled-tms');
    expect(config.url).toBe(BUNDLED_LOCAL_TMS_URL);
    expect(config.url.startsWith('/cesium/')).toBe(true);
    expect(config.offline).toBe(true);
    expect(config.label).toBe('LOCAL BUNDLED');
  });

  it('replaces imagery with a local XYZ tile folder when configured', () => {
    const defaultLocal = resolveImageryConfig({ VITE_IMAGERY_MODE: 'local-xyz' });
    expect(defaultLocal.mode).toBe('local-xyz');
    expect(defaultLocal.url).toBe(DEFAULT_LOCAL_XYZ_TEMPLATE);
    expect(defaultLocal.offline).toBe(true);

    const customLocal = resolveImageryConfig({
      VITE_IMAGERY_MODE: 'local-xyz',
      VITE_IMAGERY_URL_TEMPLATE: '/tiles/denmark-v1/{z}/{x}/{y}.png',
    });
    expect(customLocal.url).toBe('/tiles/denmark-v1/{z}/{x}/{y}.png');
    expect(customLocal.offline).toBe(true);
  });

  it('supports explicit remote imagery URL while forbidding Cesium Ion cloud URLs', () => {
    const remote = resolveImageryConfig({
      VITE_IMAGERY_MODE: 'remote-xyz',
      VITE_IMAGERY_URL_TEMPLATE: 'https://tiles.example.org/{z}/{x}/{y}.png',
    });
    expect(remote.mode).toBe('remote-xyz');
    expect(remote.offline).toBe(false);

    expect(() =>
      resolveImageryConfig({
        VITE_IMAGERY_MODE: 'remote-xyz',
        VITE_IMAGERY_URL_TEMPLATE: 'https://assets.ion.cesium.com/123/{z}/{x}/{y}.png',
      })
    ).toThrow(/forbidden/i);

    expect(() =>
      resolveImageryConfig({
        VITE_IMAGERY_MODE: 'remote-xyz',
      })
    ).toThrow(/requires an explicit/i);
  });

  it('contains no Cesium Ion access token and disables Ion widgets in GlobePage', () => {
    const globeSource = readFileSync(resolve(__dirname, 'GlobePage.tsx'), 'utf8');
    // Ion.defaultAccessToken must only ever be cleared to empty string.
    expect(globeSource).toContain("Ion.defaultAccessToken = ''");
    expect(globeSource).not.toMatch(/Ion\.defaultAccessToken\s*=\s*['"][^'"]+['"]/);
    expect(globeSource).not.toMatch(/ion\.cesium\.com|api\.cesium\.com/i);
    // Ion-backed widgets must stay disabled.
    expect(globeSource).toContain('baseLayer={false}');
    expect(globeSource).toContain('geocoder={false}');
    expect(globeSource).toContain('baseLayerPicker={false}');
  });
});
