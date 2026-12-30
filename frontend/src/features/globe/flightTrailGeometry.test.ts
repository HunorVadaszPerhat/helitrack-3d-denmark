import { describe, expect, it } from 'vitest';
import {
  altitudeToColor,
  buildSelectedCurtainInstances,
  computeAgeFadeAlpha,
  DEFAULT_TRAIL_MAX_AGE_MS,
  METRES_PER_FOOT,
  MIN_TRAIL_ALPHA,
  TrailGeometryCache,
  type AircraftTrailData,
  type TrailPointTuple,
} from './flightTrailGeometry';
import { MAX_FRAME_BUDGET_MS } from './renderPerformance';

function generateSyntheticTrails(trailCount: number, pointsPerTrail: number, nowMs: number): AircraftTrailData[] {
  const trails: AircraftTrailData[] = [];
  for (let i = 0; i < trailCount; i++) {
    const icao24 = `458${(0x100 + i).toString(16).toUpperCase()}`;
    const baseLon = 6.0 + (i % 10) * 0.65;
    const baseLat = 54.8 + Math.floor(i / 10) * 0.45;
    const points: TrailPointTuple[] = [];
    for (let p = 0; p < pointsPerTrail; p++) {
      const progress = p / (pointsPerTrail - 1);
      const lon = baseLon + progress * 0.8;
      const lat = baseLat + Math.sin(progress * Math.PI) * 0.12;
      const altFt = 300 + 1800 * Math.sin(progress * Math.PI);
      const epochMs = nowMs - Math.round((1 - progress) * 60 * 60 * 1000);
      points.push([lon, lat, altFt * METRES_PER_FOOT, epochMs]);
    }
    trails.push({
      icao24,
      segments: [
        {
          sourceId: 'sim-50-trails',
          verticalReference: 'WGS84_ELLIPSOID',
          startedAt: new Date(nowMs - 3600_000).toISOString(),
          endedAt: new Date(nowMs).toISOString(),
          pointCount: points.length,
          points,
        },
      ],
    });
  }
  return trails;
}

describe('3D flight trails on the globe (Sub-Task 2.2.5)', () => {
  it('maps low, transit, and high altitudes to distinct colour bands', () => {
    const low = altitudeToColor(250 * METRES_PER_FOOT, 1.0);
    const transit = altitudeToColor(1500 * METRES_PER_FOOT, 1.0);
    const high = altitudeToColor(6500 * METRES_PER_FOOT, 1.0);

    // Low is amber-orange (high red), transit is emerald (high green), high is indigo (high blue).
    expect(low.red).toBeGreaterThan(low.blue);
    expect(transit.green).toBeGreaterThan(transit.red);
    expect(high.blue).toBeGreaterThan(high.green);
  });

  it('fades trail opacity smoothly with age down to MIN_TRAIL_ALPHA', () => {
    const now = Date.parse('2026-12-30T12:00:00Z');
    const fresh = computeAgeFadeAlpha(now, now, DEFAULT_TRAIL_MAX_AGE_MS);
    const mid = computeAgeFadeAlpha(now - DEFAULT_TRAIL_MAX_AGE_MS / 2, now, DEFAULT_TRAIL_MAX_AGE_MS);
    const old = computeAgeFadeAlpha(now - DEFAULT_TRAIL_MAX_AGE_MS, now, DEFAULT_TRAIL_MAX_AGE_MS);

    expect(fresh).toBeCloseTo(1.0, 5);
    expect(mid).toBeGreaterThan(MIN_TRAIL_ALPHA);
    expect(mid).toBeLessThan(1.0);
    expect(old).toBeCloseTo(MIN_TRAIL_ALPHA, 5);
  });

  it('builds a vertical curtain only for the selected aircraft', () => {
    const now = Date.parse('2026-12-30T12:00:00Z');
    const trails = generateSyntheticTrails(3, 10, now);

    expect(buildSelectedCurtainInstances(null)).toHaveLength(0);
    const curtain = buildSelectedCurtainInstances(trails[1] ?? null);
    expect(curtain).toHaveLength(1);
    expect(curtain[0]?.id).toBe(`curtain-${trails[1]?.icao24}-0`);
  });

  it('holds >= 50 FPS (p95 <= 20 ms/frame) across 120 frames with 50 trails and a selected curtain', () => {
    const now = Date.parse('2026-12-30T12:00:00Z');
    const trails = generateSyntheticTrails(50, 32, now);
    const selected = trails[0]!;
    const cache = new TrailGeometryCache();

    // Prime cache on initial load.
    cache.sync(trails, now, selected.icao24);

    const frameTimesMs: number[] = [];
    for (let frame = 0; frame < 120; frame++) {
      // Simulate live surveillance cadence: 2 active helicopters append a new vertex each frame
      // while all 50 trails stay rendered and the selected curtain updates continuously.
      const frameTime = now + frame * 16;
      const updatedIdx = frame % trails.length;
      const target = trails[updatedIdx]!;
      const seg = target.segments[0]!;
      const last = seg.points[seg.points.length - 1]!;
      trails[updatedIdx] = {
        icao24: target.icao24,
        segments: [
          {
            ...seg,
            endedAt: new Date(frameTime).toISOString(),
            pointCount: seg.points.length,
            points: [...seg.points.slice(1), [last[0] + 0.0005, last[1], last[2], frameTime]],
          },
        ],
      };

      const start = performance.now();
      const instances = cache.sync(trails, frameTime, selected.icao24);
      const curtain = buildSelectedCurtainInstances(trails[0]!);
      const elapsed = performance.now() - start;

      expect(instances).toHaveLength(50);
      expect(curtain).toHaveLength(1);
      frameTimesMs.push(elapsed);
    }

    frameTimesMs.sort((a, b) => a - b);
    const p50 = frameTimesMs[Math.floor(frameTimesMs.length * 0.5)]!;
    const p95 = frameTimesMs[Math.ceil(frameTimesMs.length * 0.95) - 1]!;
    const effectiveFps = p95 > 0 ? Math.round(1000 / p95) : 999;

    console.log(
      `[2.2.5] 50 trails + selected curtain (120 frames): p50=${p50.toFixed(2)} ms, p95=${p95.toFixed(2)} ms (budget <= ${MAX_FRAME_BUDGET_MS} ms for 50 FPS; effective p95 FPS=${effectiveFps})`
    );

    expect(p95).toBeLessThanOrEqual(MAX_FRAME_BUDGET_MS);
  });
});
