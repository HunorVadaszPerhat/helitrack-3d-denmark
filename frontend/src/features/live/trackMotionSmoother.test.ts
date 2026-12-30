import { describe, expect, it } from 'vitest';
import {
  EARTH_RADIUS_METRES,
  extrapolateLatLon,
  haversineDistanceMetres,
  MAX_EXTRAPOLATION_SECONDS,
  TrackMotionSmoother,
  type MotionReport,
} from './trackMotionSmoother';

function alongTrackStepMetres(
  prevLat: number,
  prevLon: number,
  nextLat: number,
  nextLon: number,
  trackDeg: number
): number {
  const degToRad = Math.PI / 180;
  const cosLat = Math.cos(prevLat * degToRad);
  const dNorth = (nextLat - prevLat) * degToRad * EARTH_RADIUS_METRES;
  const dEast = (nextLon - prevLon) * degToRad * EARTH_RADIUS_METRES * cosLat;
  const rad = trackDeg * degToRad;
  return dNorth * Math.cos(rad) + dEast * Math.sin(rad);
}

describe('TrackMotionSmoother (Sub-Task 2.3.4)', () => {
  it('straight flight extrapolation stays well within 100 m of the next report', () => {
    const smoother = new TrackMotionSmoother();
    const trackKey = '458801:sim-north-sea';
    const speedKt = 130; // ~66.88 m/s Esbjerg -> Tyra East cruise
    const trackDeg = 276;
    const t0 = Date.parse('2026-12-30T16:00:00Z');

    let trueLat = 55.5259;
    let trueLon = 8.5534;
    let worstPredictionErrorM = 0;

    // Seed initial report.
    smoother.ingestReport(
      {
        trackKey,
        latitude: trueLat,
        longitude: trueLon,
        altitudeMetres: 457.2,
        groundSpeedKnots: speedKt,
        trueTrackDegrees: trackDeg,
        timeOfApplicabilityMs: t0,
      },
      t0 + 200
    );

    // 20 consecutive 5-second updates with deterministic small GPS jitter (~12 m).
    for (let step = 1; step <= 20; step++) {
      const reportTime = t0 + step * 5_000;
      const advanced = extrapolateLatLon(trueLat, trueLon, speedKt, trackDeg, 5);
      trueLat = advanced.latitude;
      trueLon = advanced.longitude;

      // Sample extrapolated position right as the next report applies.
      const predicted = smoother.sample(trackKey, reportTime)!;
      const noisyLat = trueLat + (step % 2 === 0 ? 0.00008 : -0.00008); // ~9 m
      const noisyLon = trueLon + (step % 3 === 0 ? 0.0001 : -0.0001); // ~6 m

      const errorM = haversineDistanceMetres(
        predicted.latitude,
        predicted.longitude,
        noisyLat,
        noisyLon
      );
      worstPredictionErrorM = Math.max(worstPredictionErrorM, errorM);

      smoother.ingestReport(
        {
          trackKey,
          latitude: noisyLat,
          longitude: noisyLon,
          altitudeMetres: 457.2,
          groundSpeedKnots: speedKt,
          trueTrackDegrees: trackDeg,
          timeOfApplicabilityMs: reportTime,
        },
        reportTime + 200
      );
    }

    expect(worstPredictionErrorM).toBeLessThanOrEqual(100);
  });

  it('never jumps backwards during deceleration, GPS jitter, or delayed reports (60 FPS)', () => {
    const smoother = new TrackMotionSmoother(1_500);
    const trackKey = '458802:sim-north-sea';
    const trackDeg = 276;
    const t0 = Date.parse('2026-12-30T16:10:00Z');

    // Report 1: cruising at 130 kt.
    const r1: MotionReport = {
      trackKey,
      latitude: 55.55,
      longitude: 8.2,
      altitudeMetres: 450,
      groundSpeedKnots: 130,
      trueTrackDegrees: trackDeg,
      timeOfApplicabilityMs: t0,
    };
    smoother.ingestReport(r1, t0);

    // Report 2 arrives 4 s later after sudden deceleration (helicopter only moved 3 s worth of 130 kt,
    // so naive extrapolation overshot by ~67 m!).
    const r2Pos = extrapolateLatLon(r1.latitude, r1.longitude, 130, trackDeg, 3.0);
    const r2: MotionReport = {
      trackKey,
      latitude: r2Pos.latitude,
      longitude: r2Pos.longitude,
      altitudeMetres: 430,
      groundSpeedKnots: 90,
      trueTrackDegrees: trackDeg,
      timeOfApplicabilityMs: t0 + 4_000,
    };

    // Report 3 arrives late (1.2 s after its applicability timestamp).
    const r3Pos = extrapolateLatLon(r2.latitude, r2.longitude, 90, trackDeg, 3.5);
    const r3: MotionReport = {
      trackKey,
      latitude: r3Pos.latitude,
      longitude: r3Pos.longitude,
      altitudeMetres: 420,
      groundSpeedKnots: 90,
      trueTrackDegrees: trackDeg,
      timeOfApplicabilityMs: t0 + 7_500,
    };

    let prev = smoother.sample(trackKey, t0)!;
    let minAlongTrackM = Number.POSITIVE_INFINITY;

    for (let ms = 16; ms <= 10_000; ms += 16) {
      const now = t0 + ms;
      if (ms === 4_000) {
        smoother.ingestReport(r2, now);
      }
      if (ms === 8_704) {
        // Delayed arrival of r3 (1.2 s after applicability).
        smoother.ingestReport(r3, now);
      }

      const curr = smoother.sample(trackKey, now)!;
      const stepM = alongTrackStepMetres(
        prev.latitude,
        prev.longitude,
        curr.latitude,
        curr.longitude,
        trackDeg
      );
      minAlongTrackM = Math.min(minAlongTrackM, stepM);
      prev = curr;
    }

    expect(minAlongTrackM).toBeGreaterThanOrEqual(-1e-6);
  });

  it('holds hovering aircraft steady and caps extrapolation at MAX_EXTRAPOLATION_SECONDS', () => {
    const hover = extrapolateLatLon(55.485, 7.84, 0, 180, 10);
    expect(hover.latitude).toBe(55.485);
    expect(hover.longitude).toBe(7.84);

    const capped = extrapolateLatLon(55.52, 8.55, 130, 276, 120);
    const atMax = extrapolateLatLon(55.52, 8.55, 130, 276, MAX_EXTRAPOLATION_SECONDS);
    expect(capped.clampedSeconds).toBe(MAX_EXTRAPOLATION_SECONDS);
    expect(capped.latitude).toBeCloseTo(atMax.latitude, 9);
    expect(capped.longitude).toBeCloseTo(atMax.longitude, 9);
  });
});
