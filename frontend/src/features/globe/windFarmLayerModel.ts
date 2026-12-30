import {
  Cartesian3,
  Color,
  ColorGeometryInstanceAttribute,
  CylinderGeometry,
  GeometryInstance,
  Matrix3,
  Matrix4,
  Transforms,
} from 'cesium';
import { HeightReferenceService } from './heightReferenceService';

export interface WindTurbineDto {
  gsrnId: string;
  windFarmName: string;
  offshore: boolean;
  latitude: number;
  longitude: number;
  utm32EastingMetres: number;
  utm32NorthingMetres: number;
  hubHeightMetres: number;
  rotorDiameterMetres: number;
  foundationTopMetres: number | null;
  source: string;
  registerDate: string;
}

export interface TurbineObstacleGeometryDto {
  turbine: WindTurbineDto;
  rotorRadiusMetres: number;
  tipHeightAboveFoundationMetres: number;
  hubHeightMslMetres: number | null;
  tipHeightMslMetres: number | null;
  tipHeightMslFeet: number | null;
  lowerSweptBladeMslMetres: number | null;
  foundationHeightMissing: boolean;
  quality: 'COMPLETE' | 'MISSING_FOUNDATION_HEIGHT';
  warningFlag: string | null;
}

export interface TurbineGeometryResponseDto {
  source: string;
  registerDate: string;
  count: number;
  missingFoundationCount: number;
  geometries: TurbineObstacleGeometryDto[];
}

export interface OffshoreHelideck {
  id: string;
  name: string;
  latitude: number;
  longitude: number;
  deckElevationMslMetres: number;
  htzRadiusMetres: number;
}

export interface WindFarmOutline {
  windFarmName: string;
  turbineCount: number;
  maxTipHeightMetres: number;
  positions: Cartesian3[];
  labelPosition: Cartesian3;
  labelText: string;
}

export interface InstancedTurbineBatch {
  towerInstances: GeometryInstance[];
  rotorDiscInstances: GeometryInstance[];
  turbineCount: number;
}

const METRES_PER_FOOT = 0.3048;
const CONSERVATIVE_MISSING_FOUNDATION_METRES = 25.0;
const TOWER_RADIUS_METRES = 4.5;
const ROTOR_DISC_THICKNESS_METRES = 3.0;
const NM_TO_METRES = 1852.0;

/**
 * Six major Danish North Sea offshore helidecks and 1.5 NM helicopter traffic zones (HTZ)
 * referenced in the HeliTrack 3D Denmark chart (Sub-Task 2.6.5).
 */
export const DANISH_OFFSHORE_HELIDECKS: readonly OffshoreHelideck[] = [
  {
    id: 'EKTY',
    name: 'Tyra East',
    latitude: 55.719,
    longitude: 4.797,
    deckElevationMslMetres: 38.0,
    htzRadiusMetres: 1.5 * NM_TO_METRES,
  },
  {
    id: 'EKHF',
    name: 'Halfdan',
    latitude: 55.541,
    longitude: 4.991,
    deckElevationMslMetres: 36.0,
    htzRadiusMetres: 1.5 * NM_TO_METRES,
  },
  {
    id: 'EKHR',
    name: 'Harald',
    latitude: 56.348,
    longitude: 4.269,
    deckElevationMslMetres: 35.0,
    htzRadiusMetres: 1.5 * NM_TO_METRES,
  },
  {
    id: 'EKSR',
    name: 'Siri',
    latitude: 56.483,
    longitude: 4.917,
    deckElevationMslMetres: 34.0,
    htzRadiusMetres: 1.5 * NM_TO_METRES,
  },
  {
    id: 'EKSA',
    name: 'Syd Arne',
    latitude: 56.079,
    longitude: 4.23,
    deckElevationMslMetres: 37.0,
    htzRadiusMetres: 1.5 * NM_TO_METRES,
  },
  {
    id: 'EKNI',
    name: 'Nini',
    latitude: 56.633,
    longitude: 5.317,
    deckElevationMslMetres: 33.0,
    htzRadiusMetres: 1.5 * NM_TO_METRES,
  },
];

/**
 * Formats the mandatory HT-OBS-02 obstacle data attribution text showing data source, register
 * date, turbine count, and any missing-foundation warning count.
 */
export function formatObstacleAttribution(
  source: string,
  registerDate: string,
  turbineCount: number,
  missingFoundationCount: number
): string {
  const base = `Obstacles: ${turbineCount} turbines · ${source} · Register ${registerDate}`;
  return missingFoundationCount > 0
    ? `${base} · [!] ${missingFoundationCount} missing foundation height`
    : base;
}

const UNIT_TOWER_GEOMETRY = new CylinderGeometry({
  length: 1.0,
  topRadius: TOWER_RADIUS_METRES * 0.75,
  bottomRadius: TOWER_RADIUS_METRES,
  slices: 8,
});

const UNIT_ROTOR_DISC_GEOMETRY = new CylinderGeometry({
  length: ROTOR_DISC_THICKNESS_METRES,
  topRadius: 1.0,
  bottomRadius: 1.0,
  slices: 16,
});

const TILT_VERTICAL_MATRIX = Matrix4.fromRotation(Matrix3.fromRotationX(Math.PI / 2));

const TOWER_COLOR_COMPLETE = ColorGeometryInstanceAttribute.fromColor(
  Color.WHITESMOKE.withAlpha(0.92)
);
const TOWER_COLOR_MISSING_FOUNDATION = ColorGeometryInstanceAttribute.fromColor(
  Color.ORANGE.withAlpha(0.95)
);
const DISC_COLOR_COMPLETE = ColorGeometryInstanceAttribute.fromColor(Color.CYAN.withAlpha(0.32));
const DISC_COLOR_MISSING_FOUNDATION = ColorGeometryInstanceAttribute.fromColor(
  Color.ORANGERED.withAlpha(0.4)
);

/**
 * Builds GPU-instanced CesiumJS {@link GeometryInstance} batches for all offshore wind turbine
 * towers and swept rotor discs (Sub-Task 2.6.5).
 *
 * Batching into two shared {@link Primitive} draw calls keeps rendering at >= 50 FPS even when
 * every Danish offshore turbine (700+) is simultaneously on screen.
 */
export function buildInstancedTurbineBatch(
  geometries: readonly TurbineObstacleGeometryDto[],
  heightReference: HeightReferenceService = new HeightReferenceService()
): InstancedTurbineBatch {
  const count = geometries.length;
  const towerInstances: GeometryInstance[] = [];
  const rotorDiscInstances: GeometryInstance[] = [];

  const scratchOrigin = new Cartesian3();
  const scratchScale = new Cartesian3();
  const scratchOffset = new Cartesian3();
  const scratchEnu = new Matrix4();
  const scratchScaleMat = new Matrix4();
  const scratchLocal = new Matrix4();
  const scratchTrans = new Matrix4();

  for (let i = 0; i < count; i++) {
    const geom = geometries[i]!;
    const t = geom.turbine;
    const hubMslMetres =
      geom.hubHeightMslMetres ?? t.hubHeightMetres + CONSERVATIVE_MISSING_FOUNDATION_METRES;

    const seaLevelEllipsoidM = heightReference.mslFeetToEllipsoidMetres(0, t.latitude, t.longitude);

    // Compute local ENU frame once per turbine at sea level.
    Cartesian3.fromDegrees(t.longitude, t.latitude, seaLevelEllipsoidM, undefined, scratchOrigin);
    Transforms.eastNorthUpToFixedFrame(scratchOrigin, undefined, scratchEnu);

    // 1. Tower instance (vertical cylinder from sea level to hub height).
    Cartesian3.fromElements(0.0, 0.0, hubMslMetres / 2.0, scratchOffset);
    Matrix4.fromTranslation(scratchOffset, scratchTrans);
    Cartesian3.fromElements(1.0, 1.0, hubMslMetres, scratchScale);
    Matrix4.fromScale(scratchScale, scratchScaleMat);
    Matrix4.multiply(scratchTrans, scratchScaleMat, scratchLocal);
    const towerMatrix = Matrix4.multiply(scratchEnu, scratchLocal, new Matrix4());

    towerInstances.push(
      new GeometryInstance({
        id: `turbine-tower-${t.gsrnId}`,
        geometry: UNIT_TOWER_GEOMETRY,
        modelMatrix: towerMatrix,
        attributes: {
          color: geom.foundationHeightMissing
            ? TOWER_COLOR_MISSING_FOUNDATION
            : TOWER_COLOR_COMPLETE,
        },
      })
    );

    // 2. Swept rotor disc instance at hub height with radius = rotorRadiusMetres.
    Cartesian3.fromElements(0.0, 0.0, hubMslMetres, scratchOffset);
    Matrix4.fromTranslation(scratchOffset, scratchTrans);
    Cartesian3.fromElements(geom.rotorRadiusMetres, geom.rotorRadiusMetres, 1.0, scratchScale);
    Matrix4.fromScale(scratchScale, scratchScaleMat);
    Matrix4.multiply(TILT_VERTICAL_MATRIX, scratchScaleMat, scratchLocal);
    Matrix4.multiply(scratchTrans, scratchLocal, scratchLocal);
    const discMatrix = Matrix4.multiply(scratchEnu, scratchLocal, new Matrix4());

    rotorDiscInstances.push(
      new GeometryInstance({
        id: `turbine-rotor-${t.gsrnId}`,
        geometry: UNIT_ROTOR_DISC_GEOMETRY,
        modelMatrix: discMatrix,
        attributes: {
          color: geom.foundationHeightMissing ? DISC_COLOR_MISSING_FOUNDATION : DISC_COLOR_COMPLETE,
        },
      })
    );
  }

  return {
    towerInstances,
    rotorDiscInstances,
    turbineCount: count,
  };
}

/**
 * Groups offshore turbines by wind farm name and builds closed farm outline polylines + labels
 * (Sub-Task 2.6.5).
 */
export function buildWindFarmOutlines(
  geometries: readonly TurbineObstacleGeometryDto[],
  heightReference: HeightReferenceService = new HeightReferenceService()
): WindFarmOutline[] {
  const byFarm = new Map<string, TurbineObstacleGeometryDto[]>();
  for (const g of geometries) {
    const key = g.turbine.windFarmName;
    const list = byFarm.get(key);
    if (list) {
      list.push(g);
    } else {
      byFarm.set(key, [g]);
    }
  }

  const outlines: WindFarmOutline[] = [];
  for (const [windFarmName, items] of byFarm.entries()) {
    let sumLat = 0;
    let sumLon = 0;
    let maxTipM = 0;
    const pts: Array<{ lon: number; lat: number }> = [];

    for (const item of items) {
      sumLat += item.turbine.latitude;
      sumLon += item.turbine.longitude;
      const tipM =
        item.tipHeightMslMetres ??
        item.tipHeightAboveFoundationMetres + CONSERVATIVE_MISSING_FOUNDATION_METRES;
      if (tipM > maxTipM) {
        maxTipM = tipM;
      }
      pts.push({ lon: item.turbine.longitude, lat: item.turbine.latitude });
    }

    const centroidLat = sumLat / items.length;
    const centroidLon = sumLon / items.length;
    const outlineRing = computeBufferedOutline(pts);
    const seaEllipsoidM = heightReference.mslFeetToEllipsoidMetres(0, centroidLat, centroidLon);
    const labelEllipsoidM = heightReference.mslFeetToEllipsoidMetres(
      (maxTipM + 40.0) / METRES_PER_FOOT,
      centroidLat,
      centroidLon
    );

    const positions = outlineRing.map((p) =>
      Cartesian3.fromDegrees(p.lon, p.lat, seaEllipsoidM + 15.0)
    );
    const maxTipFt = Math.round(maxTipM / METRES_PER_FOOT);

    outlines.push({
      windFarmName,
      turbineCount: items.length,
      maxTipHeightMetres: maxTipM,
      positions,
      labelPosition: Cartesian3.fromDegrees(centroidLon, centroidLat, labelEllipsoidM),
      labelText: `${windFarmName} (${items.length})\nMax Tip ${Math.round(maxTipM)} m (${maxTipFt} ft MSL)`,
    });
  }

  return outlines.sort((a, b) => a.windFarmName.localeCompare(b.windFarmName));
}

function paddedBoundingRect(
  pts: ReadonlyArray<{ lon: number; lat: number }>
): Array<{ lon: number; lat: number }> {
  const padLon = 0.012;
  const padLat = 0.007;
  let minLon = Number.POSITIVE_INFINITY;
  let maxLon = Number.NEGATIVE_INFINITY;
  let minLat = Number.POSITIVE_INFINITY;
  let maxLat = Number.NEGATIVE_INFINITY;
  for (const p of pts) {
    if (p.lon < minLon) minLon = p.lon;
    if (p.lon > maxLon) maxLon = p.lon;
    if (p.lat < minLat) minLat = p.lat;
    if (p.lat > maxLat) maxLat = p.lat;
  }
  return [
    { lon: minLon - padLon, lat: minLat - padLat },
    { lon: maxLon + padLon, lat: minLat - padLat },
    { lon: maxLon + padLon, lat: maxLat + padLat },
    { lon: minLon - padLon, lat: maxLat + padLat },
    { lon: minLon - padLon, lat: minLat - padLat },
  ];
}

function computeBufferedOutline(
  pts: ReadonlyArray<{ lon: number; lat: number }>
): Array<{ lon: number; lat: number }> {
  if (pts.length < 3) {
    return paddedBoundingRect(pts);
  }

  // Andrew's monotone chain convex hull.
  const sorted = [...pts].sort((a, b) => (a.lon === b.lon ? a.lat - b.lat : a.lon - b.lon));
  const cross = (
    o: { lon: number; lat: number },
    a: { lon: number; lat: number },
    b: { lon: number; lat: number }
  ) => (a.lon - o.lon) * (b.lat - o.lat) - (a.lat - o.lat) * (b.lon - o.lon);

  const lower: Array<{ lon: number; lat: number }> = [];
  for (const p of sorted) {
    while (lower.length >= 2) {
      const o = lower[lower.length - 2];
      const a = lower[lower.length - 1];
      if (o && a && cross(o, a, p) <= 0) {
        lower.pop();
      } else {
        break;
      }
    }
    lower.push(p);
  }

  const upper: Array<{ lon: number; lat: number }> = [];
  for (let i = sorted.length - 1; i >= 0; i--) {
    const p = sorted[i];
    if (!p) continue;
    while (upper.length >= 2) {
      const o = upper[upper.length - 2];
      const a = upper[upper.length - 1];
      if (o && a && cross(o, a, p) <= 0) {
        upper.pop();
      } else {
        break;
      }
    }
    upper.push(p);
  }

  const hull = lower.slice(0, -1).concat(upper.slice(0, -1));
  if (hull.length < 3) {
    // Collinear turbine row (e.g. single coastal line) -> fall back to padded bounding box.
    return paddedBoundingRect(pts);
  }
  const first = hull[0];
  if (first) {
    hull.push(first);
  }
  return hull;
}
