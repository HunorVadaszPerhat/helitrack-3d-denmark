import {
  Cartesian3,
  Color,
  ColorGeometryInstanceAttribute,
  GeometryInstance,
  PolylineGeometry,
  WallGeometry,
} from 'cesium';

/** Compact trail point tuple returned by GET /api/v1/tracks/{icao24}/trail?format=json. */
export type TrailPointTuple = readonly [
  longitudeDeg: number,
  latitudeDeg: number,
  altitudeMetres: number,
  epochMs: number,
];

export interface TrailSegmentData {
  sourceId: string;
  verticalReference: string;
  startedAt: string;
  endedAt: string;
  pointCount: number;
  points: readonly TrailPointTuple[];
}

export interface AircraftTrailData {
  icao24: string;
  segments: readonly TrailSegmentData[];
}

export const METRES_PER_FOOT = 0.3048;
export const DEFAULT_TRAIL_MAX_AGE_MS = 6 * 60 * 60 * 1000; // 6 hours
export const MIN_TRAIL_ALPHA = 0.15;
export const CURTAIN_ALPHA = 0.22;

const COLOR_LOW = Color.fromCssColorString('#f59e0b'); // <= 500 ft (hover / helideck)
const COLOR_MID_LOW = Color.fromCssColorString('#10b981'); // 1,500 ft (offshore transit)
const COLOR_MID_HIGH = Color.fromCssColorString('#0ea5e9'); // 3,000 ft (mid-level)
const COLOR_HIGH = Color.fromCssColorString('#6366f1'); // >= 6,000 ft (high transit)

/**
 * Maps WGS-84 / MSL altitude (metres) to a high-contrast operational colour with the given alpha
 * (Sub-Task 2.2.5). Uses direct linear RGB channel interpolation to avoid intermediate allocations
 * during high-rate 50+ trail updates.
 */
export function altitudeToColor(altitudeMetres: number, alpha = 1.0): Color {
  const feet = altitudeMetres / METRES_PER_FOOT;
  const clampedAlpha = alpha < 0 ? 0 : alpha > 1 ? 1 : alpha;

  if (feet <= 500) {
    return new Color(COLOR_LOW.red, COLOR_LOW.green, COLOR_LOW.blue, clampedAlpha);
  }
  if (feet <= 1500) {
    const t = (feet - 500) / 1000;
    return new Color(
      COLOR_LOW.red + (COLOR_MID_LOW.red - COLOR_LOW.red) * t,
      COLOR_LOW.green + (COLOR_MID_LOW.green - COLOR_LOW.green) * t,
      COLOR_LOW.blue + (COLOR_MID_LOW.blue - COLOR_LOW.blue) * t,
      clampedAlpha
    );
  }
  if (feet <= 3000) {
    const t = (feet - 1500) / 1500;
    return new Color(
      COLOR_MID_LOW.red + (COLOR_MID_HIGH.red - COLOR_MID_LOW.red) * t,
      COLOR_MID_LOW.green + (COLOR_MID_HIGH.green - COLOR_MID_LOW.green) * t,
      COLOR_MID_LOW.blue + (COLOR_MID_HIGH.blue - COLOR_MID_LOW.blue) * t,
      clampedAlpha
    );
  }
  if (feet <= 6000) {
    const t = (feet - 3000) / 3000;
    return new Color(
      COLOR_MID_HIGH.red + (COLOR_HIGH.red - COLOR_MID_HIGH.red) * t,
      COLOR_MID_HIGH.green + (COLOR_HIGH.green - COLOR_MID_HIGH.green) * t,
      COLOR_MID_HIGH.blue + (COLOR_HIGH.blue - COLOR_MID_HIGH.blue) * t,
      clampedAlpha
    );
  }
  return new Color(COLOR_HIGH.red, COLOR_HIGH.green, COLOR_HIGH.blue, clampedAlpha);
}

/**
 * Computes age-based opacity in [MIN_TRAIL_ALPHA, 1.0] so recent trajectory segments stay bright
 * while older points fade smoothly with age (Sub-Task 2.2.5).
 */
export function computeAgeFadeAlpha(
  pointEpochMs: number,
  nowEpochMs: number,
  maxAgeMs = DEFAULT_TRAIL_MAX_AGE_MS
): number {
  if (maxAgeMs <= 0) {
    return 1.0;
  }
  const ageMs = Math.max(0, nowEpochMs - pointEpochMs);
  const fraction = Math.min(1, ageMs / maxAgeMs);
  return 1.0 - fraction * (1.0 - MIN_TRAIL_ALPHA);
}

/**
 * Builds batched Cesium {@link GeometryInstance} polylines for all aircraft trails using
 * per-vertex altitude colours and age-fade opacity so 50+ trails render in a single WebGL draw
 * call at >= 50 FPS (Sub-Task 2.2.5).
 */
export function buildTrailGeometryInstances(
  trails: readonly AircraftTrailData[],
  nowEpochMs: number,
  selectedIcao24: string | null = null,
  maxAgeMs = DEFAULT_TRAIL_MAX_AGE_MS
): GeometryInstance[] {
  const instances: GeometryInstance[] = [];

  for (const trail of trails) {
    const isSelected = selectedIcao24 !== null && trail.icao24 === selectedIcao24;
    const width = isSelected ? 3.5 : 2.0;

    for (let segIdx = 0; segIdx < trail.segments.length; segIdx++) {
      const seg = trail.segments[segIdx];
      if (!seg || seg.points.length < 2) {
        continue;
      }

      const flatCoords: number[] = [];
      const colors: Color[] = [];

      for (const pt of seg.points) {
        const altM = pt[2] > 0 ? pt[2] : 0;
        flatCoords.push(pt[0], pt[1], altM);
        const alpha = computeAgeFadeAlpha(pt[3], nowEpochMs, maxAgeMs);
        colors.push(altitudeToColor(altM, isSelected && alpha < 0.5 ? 0.5 : alpha));
      }

      const positions = Cartesian3.fromDegreesArrayHeights(flatCoords);
      instances.push(
        new GeometryInstance({
          id: `trail-${trail.icao24}-${segIdx}`,
          geometry: new PolylineGeometry({
            positions,
            width,
            colors,
            colorsPerVertex: true,
          }),
        })
      );
    }
  }

  return instances;
}

/**
 * Builds translucent vertical curtain {@link GeometryInstance} wall segments dropping straight from
 * the selected helicopter's 3D trail to sea/ground level (0 m) so operators can visually inspect
 * climb/descent profiles and clearance (Sub-Task 2.2.5).
 */
export function buildSelectedCurtainInstances(
  selectedTrail: AircraftTrailData | null
): GeometryInstance[] {
  if (!selectedTrail) {
    return [];
  }

  const curtainColor = Color.fromCssColorString('#38bdf8').withAlpha(CURTAIN_ALPHA);
  const instances: GeometryInstance[] = [];

  for (let segIdx = 0; segIdx < selectedTrail.segments.length; segIdx++) {
    const seg = selectedTrail.segments[segIdx];
    if (!seg || seg.points.length < 2) {
      continue;
    }

    const flatCoords: number[] = [];
    for (const pt of seg.points) {
      flatCoords.push(pt[0], pt[1], pt[2] > 0 ? pt[2] : 0);
    }

    instances.push(
      new GeometryInstance({
        id: `curtain-${selectedTrail.icao24}-${segIdx}`,
        geometry: WallGeometry.fromConstantHeights({
          positions: Cartesian3.fromDegreesArrayHeights(flatCoords),
          minimumHeight: 0,
        }),
        attributes: {
          color: ColorGeometryInstanceAttribute.fromColor(curtainColor),
        },
      })
    );
  }

  return instances;
}

/**
 * Incremental geometry cache for 50+ active flight trails (Sub-Task 2.2.5).
 *
 * Reuses existing Cesium {@link GeometryInstance} objects for trails whose vertices, selection
 * state, and age-fade bucket have not changed since the previous frame, eliminating per-frame GC
 * pauses while keeping 50+ trails well above 50 FPS.
 */
export class TrailGeometryCache {
  private readonly cache = new Map<string, { signature: string; instance: GeometryInstance }>();

  sync(
    trails: readonly AircraftTrailData[],
    nowEpochMs: number,
    selectedIcao24: string | null = null,
    maxAgeMs = DEFAULT_TRAIL_MAX_AGE_MS
  ): GeometryInstance[] {
    const instances: GeometryInstance[] = [];
    const activeIds = new Set<string>();
    // Quantize age-fade updates to 10-second buckets so opacity updates smoothly without thrashing.
    const ageBucket = Math.floor(nowEpochMs / 10_000);

    for (const trail of trails) {
      const isSelected = selectedIcao24 !== null && trail.icao24 === selectedIcao24;
      const width = isSelected ? 3.5 : 2.0;

      for (let segIdx = 0; segIdx < trail.segments.length; segIdx++) {
        const seg = trail.segments[segIdx];
        if (!seg || seg.points.length < 2) {
          continue;
        }

        const id = `trail-${trail.icao24}-${segIdx}`;
        activeIds.add(id);
        const signature = `${seg.endedAt}|${seg.points.length}|${isSelected ? '1' : '0'}|${ageBucket}`;
        const existing = this.cache.get(id);
        if (existing && existing.signature === signature) {
          instances.push(existing.instance);
          continue;
        }

        const flatCoords: number[] = [];
        const colors: Color[] = [];
        for (const pt of seg.points) {
          const altM = pt[2] > 0 ? pt[2] : 0;
          flatCoords.push(pt[0], pt[1], altM);
          const alpha = computeAgeFadeAlpha(pt[3], nowEpochMs, maxAgeMs);
          colors.push(altitudeToColor(altM, isSelected && alpha < 0.5 ? 0.5 : alpha));
        }

        const instance = new GeometryInstance({
          id,
          geometry: new PolylineGeometry({
            positions: Cartesian3.fromDegreesArrayHeights(flatCoords),
            width,
            colors,
            colorsPerVertex: true,
          }),
        });
        this.cache.set(id, { signature, instance });
        instances.push(instance);
      }
    }

    for (const cachedId of this.cache.keys()) {
      if (!activeIds.has(cachedId)) {
        this.cache.delete(cachedId);
      }
    }

    return instances;
  }

  clear(): void {
    this.cache.clear();
  }
}
