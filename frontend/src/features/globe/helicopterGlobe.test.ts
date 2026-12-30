import {
  Cartesian3,
  Cartesian4,
  Cartographic,
  Ellipsoid,
  Math as CesiumMath,
  Matrix3,
  Matrix4,
  Transforms,
} from 'cesium';
import { readFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';
import {
  computeTrackOrientation,
  ESBJERG_WESTBOUND_CLIMBOUT_SAMPLE,
  formatTrackDataBlock,
  HELICOPTER_SYMBOL_DATA_URI,
  MODEL_DISTANCE_CONDITION,
  MODEL_MAX_DISTANCE_METRES,
  SYMBOL_DISTANCE_CONDITION,
  trackToCartesian3,
} from './helicopterGlobe';

const __dirname = dirname(fileURLToPath(import.meta.url));

/** Computes horizontal surface distance in metres between two WGS-84 coordinates. */
function horizontalErrorMetres(lat1: number, lon1: number, lat2: number, lon2: number): number {
  const c1 = Cartesian3.fromDegrees(lon1, lat1, 0);
  const c2 = Cartesian3.fromDegrees(lon2, lat2, 0);
  return Cartesian3.distance(c1, c2);
}

describe('Helicopters on the 3D globe (1.6.3, HT-GEO-02)', () => {
  it('orients the helicopter +X nose strictly along true track, including Esbjerg westbound 276° T', () => {
    const pos = trackToCartesian3(ESBJERG_WESTBOUND_CLIMBOUT_SAMPLE);
    const enu = Transforms.eastNorthUpToFixedFrame(pos);
    const east = Cartesian3.fromCartesian4(Matrix4.getColumn(enu, 0, new Cartesian4()));
    const north = Cartesian3.fromCartesian4(Matrix4.getColumn(enu, 1, new Cartesian4()));

    for (const expectedTrack of [0, 90, 180, 270, 276]) {
      const q = computeTrackOrientation(pos, expectedTrack);
      const rot = Matrix3.fromQuaternion(q);
      const nose = Matrix3.multiplyByVector(rot, Cartesian3.UNIT_X, new Cartesian3());
      const eComp = Cartesian3.dot(nose, east);
      const nComp = Cartesian3.dot(nose, north);
      const actualBearing = (CesiumMath.toDegrees(Math.atan2(eComp, nComp)) + 360) % 360;
      const diff = Math.abs(actualBearing - expectedTrack);
      expect(Math.min(diff, 360 - diff)).toBeLessThan(0.01);
    }

    // Esbjerg westbound climbout at 276° T must point predominantly West (east component < -0.99).
    const westboundQ = computeTrackOrientation(pos, 276);
    const westboundNose = Matrix3.multiplyByVector(
      Matrix3.fromQuaternion(westboundQ),
      Cartesian3.UNIT_X,
      new Cartesian3()
    );
    expect(Cartesian3.dot(westboundNose, east)).toBeLessThan(-0.99);
    expect(Cartesian3.dot(westboundNose, north)).toBeGreaterThan(0.1);
  });

  it('places every track within 10 m horizontally of its reported WGS-84 position (HT-GEO-02)', () => {
    const checkpoints = [
      { name: 'Roskilde', latitude: 55.5856, longitude: 12.1314 },
      { name: 'Kastrup', latitude: 55.618, longitude: 12.656 },
      { name: 'Esbjerg', latitude: 55.5259, longitude: 8.5534 },
      { name: 'Tyra East', latitude: 55.719, longitude: 4.797 },
    ];

    for (const pt of checkpoints) {
      const cartesian = trackToCartesian3({
        ...ESBJERG_WESTBOUND_CLIMBOUT_SAMPLE,
        latitude: pt.latitude,
        longitude: pt.longitude,
      });
      const back = Cartographic.fromCartesian(cartesian, Ellipsoid.WGS84);
      const errMetres = horizontalErrorMetres(
        pt.latitude,
        pt.longitude,
        CesiumMath.toDegrees(back.latitude),
        CesiumMath.toDegrees(back.longitude)
      );
      expect(errMetres).toBeLessThan(10.0);
      expect(errMetres).toBeLessThan(0.01);
    }
  });

  it('uses a valid local glTF 2.0 helicopter model up close and an offline SVG symbol at distance', () => {
    expect(MODEL_DISTANCE_CONDITION.near).toBe(0);
    expect(MODEL_DISTANCE_CONDITION.far).toBe(MODEL_MAX_DISTANCE_METRES);
    expect(SYMBOL_DISTANCE_CONDITION.near).toBe(MODEL_MAX_DISTANCE_METRES);
    expect(HELICOPTER_SYMBOL_DATA_URI.startsWith('data:image/svg+xml')).toBe(true);

    const gltfPath = resolve(__dirname, '../../../public/models/helicopter.gltf');
    const gltf = JSON.parse(readFileSync(gltfPath, 'utf8'));
    expect(gltf.asset.version).toBe('2.0');
    const nodeNames = gltf.nodes.map((n: { name: string }) => n.name);
    expect(nodeNames).toEqual(['Fuselage', 'TailBoom', 'MainRotor', 'TailRotor']);
  });

  it('formats data block with callsign, altitude, speed, track, source, age, and stale warning', () => {
    const freshBlock = formatTrackDataBlock(ESBJERG_WESTBOUND_CLIMBOUT_SAMPLE);
    expect(freshBlock).toContain('SIMSHU1 [SIM]');
    expect(freshBlock).toContain('1,500 ft');
    expect(freshBlock).toContain('135 kt');
    expect(freshBlock).toContain('276° T');
    expect(freshBlock).toContain('helitrack-simulator');
    expect(freshBlock).toContain('2 s');
    expect(freshBlock).not.toContain('STALE');

    const staleBlock = formatTrackDataBlock({
      ...ESBJERG_WESTBOUND_CLIMBOUT_SAMPLE,
      dataAgeSeconds: 95,
      freshness: 'STALE',
    });
    expect(staleBlock).toContain('[!] STALE');
    expect(staleBlock).toContain('95 s');
  });
});
