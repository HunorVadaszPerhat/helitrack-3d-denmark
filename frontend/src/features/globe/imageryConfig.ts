import {
  TileMapServiceImageryProvider,
  UrlTemplateImageryProvider,
  type ImageryProvider,
} from 'cesium';

export type ImageryMode = 'bundled-tms' | 'local-xyz' | 'remote-xyz';

export interface ImageryConfig {
  mode: ImageryMode;
  url: string;
  label: string;
  offline: boolean;
}

export interface ImageryEnv {
  VITE_IMAGERY_MODE?: string;
  VITE_IMAGERY_URL_TEMPLATE?: string;
}

/** Default local TMS imagery shipped inside Cesium's local Assets directory (100% offline). */
export const BUNDLED_LOCAL_TMS_URL = '/cesium/Assets/Textures/NaturalEarthII';

/** Default local XYZ tile folder served from frontend/public/tiles/. */
export const DEFAULT_LOCAL_XYZ_TEMPLATE = '/tiles/{z}/{x}/{y}.png';

const FORBIDDEN_CESIUM_CLOUD_PATTERN = /(?:ion\.cesium\.com|api\.cesium\.com)/i;

/**
 * Resolves the active globe imagery configuration from environment variables (Sub-Task 1.6.1).
 *
 * Defaults to 100% local offline imagery (zero third-party calls, zero access tokens). A local
 * XYZ tile folder under {@code /tiles/{z}/{x}/{y}.png} can replace any remote imagery by setting
 * {@code VITE_IMAGERY_MODE=local-xyz}.
 */
export function resolveImageryConfig(env: ImageryEnv = {}): ImageryConfig {
  const rawMode = (env.VITE_IMAGERY_MODE ?? 'bundled-tms').trim().toLowerCase();
  const rawTemplate = env.VITE_IMAGERY_URL_TEMPLATE?.trim();

  if (rawTemplate && FORBIDDEN_CESIUM_CLOUD_PATTERN.test(rawTemplate)) {
    throw new Error(
      `Cesium Ion cloud URLs are forbidden (no access tokens in code): ${rawTemplate}`
    );
  }

  if (rawMode === 'local-xyz') {
    const url = rawTemplate && rawTemplate.startsWith('/') ? rawTemplate : DEFAULT_LOCAL_XYZ_TEMPLATE;
    return {
      mode: 'local-xyz',
      url,
      label: 'LOCAL TILES',
      offline: true,
    };
  }

  if (rawMode === 'remote-xyz') {
    if (!rawTemplate || !/^https?:\/\//i.test(rawTemplate)) {
      throw new Error(
        'VITE_IMAGERY_MODE=remote-xyz requires an explicit http(s):// VITE_IMAGERY_URL_TEMPLATE'
      );
    }
    return {
      mode: 'remote-xyz',
      url: rawTemplate,
      label: 'REMOTE IMAGERY',
      offline: false,
    };
  }

  return {
    mode: 'bundled-tms',
    url: BUNDLED_LOCAL_TMS_URL,
    label: 'LOCAL BUNDLED',
    offline: true,
  };
}

/** Instantiates the Cesium {@link ImageryProvider} for a resolved {@link ImageryConfig}. */
export async function createImageryProvider(config: ImageryConfig): Promise<ImageryProvider> {
  if (config.mode === 'bundled-tms') {
    return TileMapServiceImageryProvider.fromUrl(config.url);
  }
  return new UrlTemplateImageryProvider({
    url: config.url,
    minimumLevel: 0,
    maximumLevel: 18,
  });
}
