import { describe, expect, it } from 'vitest';
import { HeightReferenceService } from './heightReferenceService';
import {
  buildInstancedTurbineBatch,
  buildWindFarmOutlines,
  DANISH_OFFSHORE_HELIDECKS,
  formatObstacleAttribution,
  type TurbineObstacleGeometryDto,
} from './windFarmLayerModel';

function makeTurbineFleet(count: number): TurbineObstacleGeometryDto[] {
  const farms = [
    { name: 'Horns Rev 1', lat: 55.49, lon: 7.84 },
    { name: 'Horns Rev 3', lat: 55.69, lon: 7.68 },
    { name: 'Thor', lat: 56.36, lon: 7.72 },
    { name: 'Anholt', lat: 56.6, lon: 11.21 },
    { name: 'Kriegers Flak', lat: 55.02, lon: 12.93 },
    { name: 'Nysted', lat: 54.55, lon: 11.71 },
    { name: 'Vesterhav Nord', lat: 56.62, lon: 8.1 },
    { name: 'Vesterhav Syd', lat: 56.08, lon: 8.05 },
  ];

  const list: TurbineObstacleGeometryDto[] = [];
  for (let i = 0; i < count; i++) {
    const farm = farms[i % farms.length]!;
    const idxInFarm = Math.floor(i / farms.length);
    const row = Math.floor(idxInFarm / 10);
    const col = idxInFarm % 10;
    const lat = farm.lat + row * 0.006;
    const lon = farm.lon + col * 0.01;
    const missingFoundation = i === 0;
    list.push({
      turbine: {
        gsrnId: `570715000000${String(i + 1).padStart(6, '0')}`,
        windFarmName: farm.name,
        offshore: true,
        latitude: lat,
        longitude: lon,
        utm32EastingMetres: 420_000 + col * 650,
        utm32NorthingMetres: 6_150_000 + row * 650,
        hubHeightMetres: 105.0,
        rotorDiameterMetres: 164.0,
        foundationTopMetres: missingFoundation ? null : 14.0,
        source: 'Danish Energy Agency (Energistyrelsen)',
        registerDate: '2026-05-15',
      },
      rotorRadiusMetres: 82.0,
      tipHeightAboveFoundationMetres: 187.0,
      hubHeightMslMetres: missingFoundation ? null : 119.0,
      tipHeightMslMetres: missingFoundation ? null : 201.0,
      tipHeightMslFeet: missingFoundation ? null : 201.0 / 0.3048,
      lowerSweptBladeMslMetres: missingFoundation ? null : 37.0,
      foundationHeightMissing: missingFoundation,
      quality: missingFoundation ? 'MISSING_FOUNDATION_HEIGHT' : 'COMPLETE',
      warningFlag: missingFoundation
        ? 'Missing foundation top height: exact MSL tip height unavailable (never assumed zero)'
        : null,
    });
  }
  return list;
}

describe('Wind farm 3D layer & instancing (Sub-Task 2.6.5, HT-OBS-02)', () => {
  it('batches turbine towers & rotor discs, builds farm outlines, and defines all 6 North Sea helidecks', () => {
    const fleet = makeTurbineFleet(32);
    const heightRef = new HeightReferenceService();

    const batch = buildInstancedTurbineBatch(fleet, heightRef);
    expect(batch.turbineCount).toBe(32);
    expect(batch.towerInstances).toHaveLength(32);
    expect(batch.rotorDiscInstances).toHaveLength(32);

    const outlines = buildWindFarmOutlines(fleet, heightRef);
    expect(outlines).toHaveLength(8);
    expect(outlines.every((o) => o.positions.length >= 4)).toBe(true);
    expect(outlines.some((o) => o.windFarmName === 'Thor')).toBe(true);

    expect(DANISH_OFFSHORE_HELIDECKS.map((h) => h.name)).toEqual([
      'Tyra East',
      'Halfdan',
      'Harald',
      'Siri',
      'Syd Arne',
      'Nini',
    ]);
  });

  it('formats HT-OBS-02 obstacle data attribution with source, register date, and missing-foundation flag', () => {
    const text = formatObstacleAttribution(
      'Danish Energy Agency (Energistyrelsen)',
      '2026-05-15',
      650,
      2
    );
    expect(text).toContain('Danish Energy Agency (Energistyrelsen)');
    expect(text).toContain('2026-05-15');
    expect(text).toContain('650 turbines');
    expect(text).toContain('2 missing foundation height');
  });

  it('2.6.5: batches 700 Danish offshore turbines well within the 20 ms (50 FPS) frame budget', () => {
    const fleet = makeTurbineFleet(700);
    const heightRef = new HeightReferenceService();

    // Warm-up.
    for (let i = 0; i < 5; i++) {
      buildInstancedTurbineBatch(fleet, heightRef);
    }

    const durationsMs: number[] = [];
    for (let frame = 0; frame < 60; frame++) {
      const start = performance.now();
      const batch = buildInstancedTurbineBatch(fleet, heightRef);
      const elapsed = performance.now() - start;
      expect(batch.towerInstances).toHaveLength(700);
      durationsMs.push(elapsed);
    }

    durationsMs.sort((a, b) => a - b);
    const p50 = durationsMs[Math.floor(durationsMs.length * 0.5)] ?? 0;
    const p90 = durationsMs[Math.floor(durationsMs.length * 0.9)] ?? 0;
    const effectiveFps = p90 > 0 ? Math.round(1000 / p90) : 1000;

    console.log(
      `[2.6.5] 700 instanced offshore turbines (60 rebuilds): p50=${p50.toFixed(2)} ms, p90=${p90.toFixed(2)} ms (budget <= 20 ms for 50 FPS; effective p90 FPS=${effectiveFps})`
    );

    expect(p50).toBeLessThanOrEqual(20.0);
    expect(p90).toBeLessThanOrEqual(20.0);
  });
});
