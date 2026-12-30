import { describe, expect, it } from 'vitest';
import { trackToCartesian3 } from './helicopterGlobe';
import {
  clusterTrackLabels,
  generateSyntheticDanishTracks,
  MAX_FRAME_BUDGET_MS,
  PRIMITIVE_COLLECTION_THRESHOLD,
  selectRenderMode,
  TARGET_MIN_FPS,
} from './renderPerformance';

describe('3D globe render performance (1.6.5, HT-GEO-03)', () => {
  it('switches from entity rendering to primitive collections at the configured threshold', () => {
    expect(selectRenderMode(0)).toBe('entity');
    expect(selectRenderMode(PRIMITIVE_COLLECTION_THRESHOLD - 1)).toBe('entity');
    expect(selectRenderMode(PRIMITIVE_COLLECTION_THRESHOLD)).toBe('primitive-collection');
    expect(selectRenderMode(500)).toBe('primitive-collection');
  });

  it('clusters dense labels cleanly while never hiding an ICAO emergency squawk', () => {
    const tracks = generateSyntheticDanishTracks(500);
    const clustered = clusterTrackLabels(tracks);

    // Total accounted tracks must equal 500.
    const totalAccounted = clustered.reduce((sum, item) => sum + item.trackCount, 0);
    expect(totalAccounted).toBe(500);

    // Clustering must significantly reduce overlapping label count below 500.
    expect(clustered.length).toBeLessThan(tracks.length);

    // The emergency 7700 track must NEVER be merged into a cluster.
    const emergLabels = clustered.filter((item) => item.hasEmergency);
    expect(emergLabels).toHaveLength(1);
    expect(emergLabels[0]?.isCluster).toBe(false);
    expect(emergLabels[0]?.text).toContain('[!] EMERG 7700');
  });

  it('updates 500 tracks well within the 20 ms (50 FPS) frame budget over a 120-frame scripted run (HT-GEO-03)', () => {
    const tracks = generateSyntheticDanishTracks(500);
    expect(selectRenderMode(tracks.length)).toBe('primitive-collection');

    // Warm up JIT.
    for (let w = 0; w < 10; w++) {
      for (const t of tracks) {
        trackToCartesian3(t);
      }
      clusterTrackLabels(tracks);
    }

    const frames = 120;
    const frameTimesMs: number[] = [];
    for (let f = 0; f < frames; f++) {
      const start = performance.now();
      // Full per-frame primitive update pipeline: WGS-84 -> Cartesian3 (with geoid) + label clustering.
      for (const t of tracks) {
        trackToCartesian3(t);
      }
      const labels = clusterTrackLabels(tracks);
      expect(labels.length).toBeGreaterThan(0);
      frameTimesMs.push(performance.now() - start);
    }

    frameTimesMs.sort((a, b) => a - b);
    const p50 = frameTimesMs[Math.floor(frames * 0.5)]!;
    const p95 = frameTimesMs[Math.ceil(frames * 0.95) - 1]!;
    const effectiveFpsAtP95 = p95 > 0 ? 1000 / p95 : Number.POSITIVE_INFINITY;

    console.info(
      `[HT-GEO-03] 500-track scripted run (${frames} frames): p50=${p50.toFixed(2)} ms, p95=${p95.toFixed(2)} ms (budget <= ${MAX_FRAME_BUDGET_MS} ms for ${TARGET_MIN_FPS} FPS; effective p95 FPS=${effectiveFpsAtP95.toFixed(0)})`
    );

    expect(p95).toBeLessThan(MAX_FRAME_BUDGET_MS);
    expect(effectiveFpsAtP95).toBeGreaterThanOrEqual(TARGET_MIN_FPS);
  });
});
