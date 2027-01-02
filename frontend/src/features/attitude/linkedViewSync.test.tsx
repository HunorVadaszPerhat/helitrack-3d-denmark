import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import type { TrackView } from '../../api/generated/model';
import { LinkedAttitudeInspector } from './LinkedAttitudeInspector';
import {
  buildLinkedInspectorState,
  MAX_VIEW_CLOCK_DRIFT_MS,
  type TrackMotionSample,
} from './linkedViewSync';

function makeTrack(overrides: Partial<TrackView> = {}): TrackView {
  return {
    systemTrackNumber: 1,
    icao24: '458101',
    callsign: 'SIM-TYRA1',
    squawk: '7000',
    emergencySquawk: false,
    aircraftClass: 'HELICOPTER',
    classificationConfidence: 'HIGH',
    sourceId: 'helitrack-simulator',
    provenance: 'SIMULATED',
    latitude: 55.62,
    longitude: 6.45,
    pressureAltitudeFeet: 1500,
    geometricAltitudeFeet: 1560,
    groundSpeedKnots: 120,
    trueTrackDegrees: 270,
    onGround: false,
    timeOfApplicability: '2026-12-30T10:00:00Z',
    timeOfReceipt: '2026-12-30T10:00:00Z',
    dataAgeSeconds: 0.2,
    freshness: 'FRESH',
    label: 'OPEN',
    fused: null,
    identity: {
      identity: 'NEUTRAL',
      setBy: 'RULE',
      reason: 'Identifies itself with address and callsign',
      operatorId: null,
      since: '2026-12-30T09:59:00Z',
    },
    ...overrides,
  };
}

describe('Linked 3D globe and attitude inspector views (Sub-Task 2.8.6)', () => {
  afterEach(() => {
    cleanup();
  });

  it('keeps position and attitude synchronized within <= 100 ms across a 120-frame rate-one turn', () => {
    const startMs = Date.parse('2026-12-30T10:00:00Z');
    let prevSample: TrackMotionSample | null = null;
    let lastState = null;

    for (let frame = 0; frame < 120; frame++) {
      const clockMs = startMs + frame * 1000;
      const trackDeg = (270 + frame * 3.0) % 360; // 3°/s rate-one right turn
      const track = makeTrack({
        trueTrackDegrees: trackDeg,
        groundSpeedKnots: 120,
        pressureAltitudeFeet: 1500 + frame * 5,
      });

      const state = buildLinkedInspectorState(track, prevSample, clockMs);
      expect(state.clockDriftMs).toBeLessThanOrEqual(MAX_VIEW_CLOCK_DRIFT_MS);
      expect(state.withinSyncBudget).toBe(true);
      expect(Math.abs(state.positionTimestampMs - state.attitudeTimestampMs)).toBeLessThanOrEqual(
        100
      );

      if (frame >= 1) {
        expect(state.telemetry.rollDegrees.source).toBe('DERIVED');
        expect(Math.abs((state.telemetry.rollDegrees.value ?? 0) - 18.2)).toBeLessThanOrEqual(0.5);
      }

      prevSample = {
        trueTrackDegrees: trackDeg,
        altitudeFeet: track.pressureAltitudeFeet,
        timestampMs: clockMs,
      };
      lastState = state;
    }

    expect(lastState).not.toBeNull();
  });

  it('renders LinkedAttitudeInspector on the shared clock with DERIVED/SIMULATED tags and close action', () => {
    const clockMs = Date.parse('2026-12-30T10:01:00Z');
    const prev: TrackMotionSample = {
      trueTrackDegrees: 267,
      altitudeFeet: 1500,
      timestampMs: clockMs - 1000,
    };
    const linked = buildLinkedInspectorState(
      makeTrack({ trueTrackDegrees: 270, groundSpeedKnots: 120 }),
      prev,
      clockMs
    );
    const onClose = vi.fn();

    render(<LinkedAttitudeInspector linkedState={linked} nowMs={clockMs + 50} onClose={onClose} />);

    expect(screen.getByTestId('linked-attitude-inspector').textContent).toContain('SIM-TYRA1');
    expect(screen.getByTestId('linked-clock-sync').textContent).toContain('0 ms');
    expect(screen.getByTestId('readout-roll').textContent).toContain('[DERIVED]');
    expect(screen.getByTestId('readout-pitch').textContent).toContain('[SIMULATED]');

    fireEvent.click(screen.getByRole('button', { name: 'Close attitude inspector' }));
    expect(onClose).toHaveBeenCalledTimes(1);
  });
});
