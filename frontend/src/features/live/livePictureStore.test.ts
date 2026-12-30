import { describe, expect, it } from 'vitest';
import {
  computeReconnectDelayMs,
  LivePictureStore,
  MAX_RECONNECT_DELAY_MS,
  type LiveTrackDelta,
  type LiveTrackItem,
} from './livePictureStore';

function makeTrack(icao24: string, callsign: string, altFt: number, ts: string): LiveTrackItem {
  return {
    trackKey: `${icao24}:sim-north-sea`,
    icao24,
    sourceId: 'sim-north-sea',
    provenance: 'SIMULATED',
    callsign,
    latitude: 55.55,
    longitude: 8.1,
    pressureAltitudeFeet: altFt,
    geometricAltitudeFeet: altFt + 120,
    groundSpeedKnots: 130,
    trueTrackDegrees: 276,
    timeOfApplicability: ts,
    timeOfReceipt: ts,
  };
}

describe('LivePictureStore reconnect & gap recovery (Sub-Task 2.3.3, HT-LIV-03)', () => {
  it('grows reconnect back-off exponentially up to 15 s cap', () => {
    expect(computeReconnectDelayMs(0)).toBe(500);
    expect(computeReconnectDelayMs(1)).toBe(1000);
    expect(computeReconnectDelayMs(2)).toBe(2000);
    expect(computeReconnectDelayMs(3)).toBe(4000);
    expect(computeReconnectDelayMs(4)).toBe(8000);
    expect(computeReconnectDelayMs(5)).toBe(MAX_RECONNECT_DELAY_MS);
    expect(computeReconnectDelayMs(10)).toBe(MAX_RECONNECT_DELAY_MS);
  });

  it('repairs picture with zero missing aircraft after a 30 s network cut via delta resume (HT-LIV-03)', () => {
    const store = new LivePictureStore();
    const t0 = Date.parse('2026-12-30T16:30:00Z');

    // Initial snapshot at seq 2 with 2 helicopters.
    store.applySnapshot(
      {
        region: 'north-sea',
        sequence: 2,
        generatedAt: new Date(t0).toISOString(),
        tracks: [
          makeTrack('458801', 'SIMTYRA1', 1200, '2026-12-30T16:30:00Z'),
          makeTrack('458802', 'SIMTYRA2', 1400, '2026-12-30T16:30:00Z'),
        ],
      },
      t0
    );
    expect(store.getConnectionStatus()).toBe('live');

    // Network cut for 30 s -> heartbeat expires and client executes growing back-off attempts.
    expect(store.isHeartbeatExpired(t0 + 10_000)).toBe(true);
    const d0 = store.onDisconnect();
    const d1 = store.onDisconnect();
    const d2 = store.onDisconnect();
    expect(d0).toBe(500);
    expect(d1).toBe(1000);
    expect(d2).toBe(2000);
    expect(store.getConnectionStatus()).toBe('reconnecting');

    // On reconnect at t0 + 30s, a live delta seq 5 arrives before resume completes -> buffered!
    const liveSeq5: LiveTrackDelta = {
      region: 'north-sea',
      sequence: 5,
      type: 'UPSERT',
      trackKey: '458804:sim-north-sea',
      track: makeTrack('458804', 'SIMHALF1', 1000, '2026-12-30T16:30:31Z'),
      emittedAt: '2026-12-30T16:30:31Z',
    };
    store.applyDelta(liveSeq5, t0 + 30_000);
    expect(store.isGapDetected()).toBe(true);

    // Server answers resume(2) with missing deltas 3 and 4 -> store replays 3, 4, then buffered 5!
    store.applyResume(
      {
        region: 'north-sea',
        mode: 'DELTAS',
        snapshot: null,
        deltas: [
          {
            region: 'north-sea',
            sequence: 3,
            type: 'UPSERT',
            trackKey: '458803:sim-north-sea',
            track: makeTrack('458803', 'SIMSIRI1', 1500, '2026-12-30T16:30:15Z'),
            emittedAt: '2026-12-30T16:30:15Z',
          },
          {
            region: 'north-sea',
            sequence: 4,
            type: 'REMOVE',
            trackKey: '458802:sim-north-sea',
            track: null,
            emittedAt: '2026-12-30T16:30:22Z',
          },
        ],
        currentSequence: 4,
      },
      t0 + 30_100
    );

    expect(store.getConnectionStatus()).toBe('live');
    expect(store.isGapDetected()).toBe(false);
    expect(store.getCurrentSequence()).toBe(5);
    expect(store.getReconnectAttempt()).toBe(0);
    expect(store.getTracks().map((t) => t.icao24)).toEqual(['458801', '458803', '458804']);
  });

  it('falls back cleanly to a full snapshot when resume returns SNAPSHOT mode', () => {
    const store = new LivePictureStore();
    const t0 = Date.parse('2026-12-30T17:00:00Z');
    store.applySnapshot(
      {
        region: 'north-sea',
        sequence: 50,
        generatedAt: new Date(t0).toISOString(),
        tracks: [makeTrack('458801', 'SIMTYRA1', 1200, '2026-12-30T17:00:00Z')],
      },
      t0
    );

    store.onDisconnect();
    store.applyResume(
      {
        region: 'north-sea',
        mode: 'SNAPSHOT',
        snapshot: {
          region: 'north-sea',
          sequence: 900,
          generatedAt: new Date(t0 + 30_000).toISOString(),
          tracks: [
            makeTrack('458801', 'SIMTYRA1', 1500, '2026-12-30T17:00:30Z'),
            makeTrack('458809', 'SIMNEW1', 800, '2026-12-30T17:00:30Z'),
          ],
        },
        deltas: [],
        currentSequence: 900,
      },
      t0 + 30_000
    );

    expect(store.getConnectionStatus()).toBe('live');
    expect(store.getCurrentSequence()).toBe(900);
    expect(store.getTracks().map((t) => t.icao24)).toEqual(['458801', '458809']);
  });
});
