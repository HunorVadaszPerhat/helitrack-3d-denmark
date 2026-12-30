import { Cartographic, Ellipsoid } from 'cesium';
import { readdirSync, readFileSync, statSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';
import { trackToCartesian3 } from './helicopterGlobe';
import {
  DENMARK_FIXED_GEOID_OFFSET_METRES,
  HeightReferenceService,
  heightReferenceService,
} from './heightReferenceService';

const __dirname = dirname(fileURLToPath(import.meta.url));

// Roskilde Airport (EKRK): field elevation 44.5 m (146 ft) MSL; geoid separation +36.6 m ->
// true WGS-84 ellipsoidal ground height = 81.1 m.
const ROSKILDE_LAT = 55.5856;
const ROSKILDE_LON = 12.1314;
const ROSKILDE_FIELD_ELEVATION_MSL_METRES = 44.5;
const ROSKILDE_FIELD_ELEVATION_MSL_FEET = 146.0;
const ROSKILDE_GROUND_ELLIPSOID_METRES =
  ROSKILDE_FIELD_ELEVATION_MSL_METRES + DENMARK_FIXED_GEOID_OFFSET_METRES; // 81.1 m

function collectProductionSourceFiles(dir: string): string[] {
  const files: string[] = [];
  for (const entry of readdirSync(dir)) {
    const full = join(dir, entry);
    if (statSync(full).isDirectory()) {
      files.push(...collectProductionSourceFiles(full));
    } else if (/\.(ts|tsx)$/.test(entry) && !entry.includes('.test.')) {
      files.push(full);
    }
  }
  return files;
}

describe('Height reference service (1.6.4, HT-GEO-01)', () => {
  it('draws a helicopter parked at Roskilde within 5 m of the ground for both MSL and ellipsoid reports', () => {
    // 1. Pressure/MSL-only report (geometricAltitudeFeet null): 146 ft MSL -> 44.5 m + 36.6 m = 81.1 m.
    const parkedMslOnly = trackToCartesian3({
      latitude: ROSKILDE_LAT,
      longitude: ROSKILDE_LON,
      pressureAltitudeFeet: ROSKILDE_FIELD_ELEVATION_MSL_FEET,
      geometricAltitudeFeet: null,
    });
    const mslCarto = Cartographic.fromCartesian(parkedMslOnly, Ellipsoid.WGS84);
    expect(Math.abs(mslCarto.height - ROSKILDE_GROUND_ELLIPSOID_METRES)).toBeLessThan(5.0);
    expect(Math.abs(mslCarto.height - ROSKILDE_GROUND_ELLIPSOID_METRES)).toBeLessThan(0.1);

    // 2. Ellipsoid-referenced geometric altitude report (266.08 ft = 81.1 m ellipsoid): used directly
    //    without double-adding the 36.6 m geoid offset.
    const parkedWithGeometric = trackToCartesian3({
      latitude: ROSKILDE_LAT,
      longitude: ROSKILDE_LON,
      pressureAltitudeFeet: ROSKILDE_FIELD_ELEVATION_MSL_FEET,
      geometricAltitudeFeet: ROSKILDE_GROUND_ELLIPSOID_METRES / 0.3048,
    });
    const geoCarto = Cartographic.fromCartesian(parkedWithGeometric, Ellipsoid.WGS84);
    expect(Math.abs(geoCarto.height - ROSKILDE_GROUND_ELLIPSOID_METRES)).toBeLessThan(5.0);
    expect(Math.abs(geoCarto.height - ROSKILDE_GROUND_ELLIPSOID_METRES)).toBeLessThan(0.01);
  });

  it('round-trips ellipsoid and MSL heights exactly and supports swapping in a real geoid grid (2.4)', () => {
    const ellipsoid = heightReferenceService.mslToEllipsoidMetres(
      ROSKILDE_FIELD_ELEVATION_MSL_METRES,
      ROSKILDE_LAT,
      ROSKILDE_LON
    );
    expect(ellipsoid).toBeCloseTo(81.1, 6);
    expect(
      heightReferenceService.ellipsoidToMslMetres(ellipsoid, ROSKILDE_LAT, ROSKILDE_LON)
    ).toBeCloseTo(ROSKILDE_FIELD_ELEVATION_MSL_METRES, 6);

    // Custom spatially varying geoid model (simulating Feature 2.4 grid swap).
    const gridService = new HeightReferenceService({
      name: 'DKGEOID_MOCK',
      undulationMetres: (lat, lon) => (lon < 6 ? 41.2 : lat > 56 ? 38.0 : 36.6),
    });
    expect(gridService.mslToEllipsoidMetres(0, 55.719, 4.797)).toBeCloseTo(41.2, 6);
    expect(gridService.mslToEllipsoidMetres(0, 55.5856, 12.1314)).toBeCloseTo(36.6, 6);
  });

  it('enforces HT-GEO-01: ellipsoid-to-MSL conversion exists in exactly one service file', () => {
    const srcRoot = resolve(__dirname, '../..');
    const prodFiles = collectProductionSourceFiles(srcRoot);
    const conversionFiles = prodFiles.filter((file) => {
      const content = readFileSync(file, 'utf8');
      return (
        content.includes('mslToEllipsoid') ||
        content.includes('ellipsoidToMsl') ||
        content.includes('GEOID_OFFSET')
      );
    });

    expect(conversionFiles).toHaveLength(1);
    expect(conversionFiles[0]?.endsWith('heightReferenceService.ts')).toBe(true);
  });
});
