import {
  Cartesian3,
  CesiumTerrainProvider,
  EllipsoidTerrainProvider,
  Math as CesiumMath,
  type TerrainProvider,
} from 'cesium';

export type DanishPresetId = 'denmark' | 'roskilde' | 'kastrup' | 'esbjerg' | 'tyra';

export interface CameraPreset {
  id: DanishPresetId;
  shortcutKey: string;
  label: string;
  icaoCode: string;
  description: string;
  latitude: number;
  longitude: number;
  cameraHeightMetres: number;
  headingDegrees: number;
  pitchDegrees: number;
}

/** Maximum allowed camera transition duration (Done when: arrives within 3 s). */
export const MAX_FLY_DURATION_SECONDS = 3.0;

/** Default smooth camera fly-to duration (1.8 s — strictly within the 3 s contract). */
export const CAMERA_FLY_DURATION_SECONDS = 1.8;

/**
 * Canonical Danish airspace camera presets (Sub-Task 1.6.2).
 *
 * Includes the four roadmap operational presets (Roskilde, Kastrup, Esbjerg, Tyra East) plus a
 * full Denmark & North Sea overview. Each preset is reachable by single-key shortcut (0-4) and by
 * keyboard Tab/Enter navigation.
 */
export const DANISH_CAMERA_PRESETS: readonly CameraPreset[] = [
  {
    id: 'denmark',
    shortcutKey: '0',
    label: 'Denmark',
    icaoCode: 'EKDK',
    description: 'Denmark & North Sea FIR overview',
    latitude: 56.0,
    longitude: 9.8,
    cameraHeightMetres: 520_000,
    headingDegrees: 0,
    pitchDegrees: -78,
  },
  {
    id: 'roskilde',
    shortcutKey: '1',
    label: 'Roskilde',
    icaoCode: 'EKRK',
    description: 'Roskilde Airport training & GA helicopter hub',
    latitude: 55.5856,
    longitude: 12.1314,
    cameraHeightMetres: 3_500,
    headingDegrees: 0,
    pitchDegrees: -35,
  },
  {
    id: 'kastrup',
    shortcutKey: '2',
    label: 'Kastrup',
    icaoCode: 'EKCH',
    description: 'Copenhagen Airport control zone',
    latitude: 55.618,
    longitude: 12.656,
    cameraHeightMetres: 4_500,
    headingDegrees: 340,
    pitchDegrees: -35,
  },
  {
    id: 'esbjerg',
    shortcutKey: '3',
    label: 'Esbjerg',
    icaoCode: 'EKEB',
    description: 'Esbjerg offshore helicopter base looking westbound',
    latitude: 55.5259,
    longitude: 8.5534,
    cameraHeightMetres: 5_000,
    headingDegrees: 285,
    pitchDegrees: -32,
  },
  {
    id: 'tyra',
    shortcutKey: '4',
    label: 'Tyra East',
    icaoCode: 'TYRA',
    description: 'North Sea offshore helideck (128 NM west of Esbjerg)',
    latitude: 55.719,
    longitude: 4.797,
    cameraHeightMetres: 3_500,
    headingDegrees: 90,
    pitchDegrees: -32,
  },
];

export function findPresetById(id: DanishPresetId): CameraPreset {
  const found = DANISH_CAMERA_PRESETS.find((p) => p.id === id);
  if (!found) {
    throw new Error(`Unknown Danish camera preset: ${id}`);
  }
  return found;
}

export function findPresetByShortcut(key: string): CameraPreset | undefined {
  return DANISH_CAMERA_PRESETS.find((p) => p.shortcutKey === key);
}

/** Builds Cesium {@code camera.flyTo} options guaranteed to arrive within {@value #MAX_FLY_DURATION_SECONDS} s. */
export function buildFlyToOptions(
  preset: CameraPreset,
  durationSeconds: number = CAMERA_FLY_DURATION_SECONDS
) {
  if (!Number.isFinite(durationSeconds) || durationSeconds <= 0 || durationSeconds > MAX_FLY_DURATION_SECONDS) {
    throw new Error(
      `Camera fly duration must be in (0, ${MAX_FLY_DURATION_SECONDS}], got: ${durationSeconds}`
    );
  }
  return {
    destination: Cartesian3.fromDegrees(
      preset.longitude,
      preset.latitude,
      preset.cameraHeightMetres
    ),
    orientation: {
      heading: CesiumMath.toRadians(preset.headingDegrees),
      pitch: CesiumMath.toRadians(preset.pitchDegrees),
      roll: 0.0,
    },
    duration: durationSeconds,
  };
}

export interface TerrainEnv {
  VITE_TERRAIN_URL?: string;
}

export interface TerrainConfig {
  mode: 'ellipsoid' | 'local-quantized-mesh';
  url: string | null;
  label: string;
}

const FORBIDDEN_CESIUM_CLOUD_PATTERN = /(?:ion\.cesium\.com|api\.cesium\.com)/i;

/** Resolves offline-first terrain configuration (defaults to WGS-84 ellipsoid with zero network calls). */
export function resolveTerrainConfig(env: TerrainEnv = {}): TerrainConfig {
  const rawUrl = env.VITE_TERRAIN_URL?.trim();
  if (!rawUrl) {
    return {
      mode: 'ellipsoid',
      url: null,
      label: 'WGS-84 ELLIPSOID',
    };
  }
  if (FORBIDDEN_CESIUM_CLOUD_PATTERN.test(rawUrl)) {
    throw new Error(`Cesium Ion terrain URLs are forbidden (no access tokens in code): ${rawUrl}`);
  }
  return {
    mode: 'local-quantized-mesh',
    url: rawUrl,
    label: 'LOCAL TERRAIN',
  };
}

export async function createTerrainProvider(config: TerrainConfig): Promise<TerrainProvider> {
  if (config.mode === 'local-quantized-mesh' && config.url) {
    return CesiumTerrainProvider.fromUrl(config.url);
  }
  return new EllipsoidTerrainProvider();
}
