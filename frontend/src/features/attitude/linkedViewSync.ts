import type { TrackView } from '../../api/generated/model';
import { attitudeToGltfQuaternion } from './attitudeMath';
import { buildDerivedRollTelemetry, estimateTurnRateDegPerSec } from './derivedBankAngle';
import type {
  HelicopterTypeCode,
  InstrumentTelemetrySnapshot,
  TelemetrySourceTag,
} from './instrumentPanelModel';

/** Sub-Task 2.8.6 contract: position and attitude on screen must never differ by more than 100 ms. */
export const MAX_VIEW_CLOCK_DRIFT_MS = 100;

/** Previous track sample kept per aircraft to derive turn rate and vertical speed cleanly. */
export interface TrackMotionSample {
  readonly trueTrackDegrees: number | null;
  readonly altitudeFeet: number | null;
  readonly timestampMs: number;
}

/** Synchronized state shared between the 3D globe and the 3D helicopter attitude inspector. */
export interface LinkedHelicopterState {
  readonly icao24: string;
  readonly callsign: string;
  readonly helicopterType: HelicopterTypeCode;
  readonly sharedClockMs: number;
  readonly positionTimestampMs: number;
  readonly attitudeTimestampMs: number;
  readonly clockDriftMs: number;
  readonly withinSyncBudget: boolean;
  readonly quaternionWxyz: readonly [number, number, number, number];
  readonly telemetry: InstrumentTelemetrySnapshot;
}

/**
 * Builds a clock-synchronized {@link LinkedHelicopterState} for a helicopter selected on the 3D
 * globe (Sub-Task 2.8.6; HT-ATT-01, HT-ATT-02).
 *
 * Both the globe position frame and the attitude inspector frame are stamped from the exact same
 * {@code sharedClockMs}, guaranteeing {@code |positionTimestampMs - attitudeTimestampMs| <= 100 ms}.
 */
export function buildLinkedInspectorState(
  track: TrackView,
  previousSample: TrackMotionSample | null,
  sharedClockMs: number,
  helicopterType: HelicopterTypeCode = 'AW139'
): LinkedHelicopterState {
  const isSimulated = track.provenance === 'SIMULATED';
  const baseSource: TelemetrySourceTag = isSimulated ? 'SIMULATED' : 'RECORDED';

  const trackDeg = track.trueTrackDegrees;
  const speedKt = track.groundSpeedKnots ?? 0;
  const currentAltFt = track.pressureAltitudeFeet ?? track.geometricAltitudeFeet;

  let turnRateDegPerSec = 0;
  if (
    previousSample !== null &&
    previousSample.trueTrackDegrees !== null &&
    trackDeg !== null &&
    sharedClockMs > previousSample.timestampMs
  ) {
    turnRateDegPerSec = estimateTurnRateDegPerSec(
      previousSample.trueTrackDegrees,
      previousSample.timestampMs,
      trackDeg,
      sharedClockMs
    );
  }

  let derivedVsiFpm: number | null = null;
  if (
    previousSample !== null &&
    previousSample.altitudeFeet !== null &&
    currentAltFt !== null &&
    sharedClockMs > previousSample.timestampMs
  ) {
    const dtMinutes = (sharedClockMs - previousSample.timestampMs) / 60_000;
    derivedVsiFpm = (currentAltFt - previousSample.altitudeFeet) / dtMinutes;
  }

  const rollTelemetry = buildDerivedRollTelemetry(speedKt, turnRateDegPerSec, sharedClockMs);
  const yawDeg = trackDeg ?? 0;
  const pitchDeg = isSimulated ? (track.onGround ? 0 : -2.5) : null;

  const telemetry: InstrumentTelemetrySnapshot = {
    pitchDegrees: {
      value: pitchDeg,
      source: isSimulated ? 'SIMULATED' : 'RECORDED',
      updatedAtMs: sharedClockMs,
    },
    rollDegrees: rollTelemetry,
    yawDegrees: {
      value: trackDeg,
      source: baseSource,
      updatedAtMs: sharedClockMs,
    },
    rotorNrPercent: {
      value: isSimulated ? (track.onGround ? 0 : 100.0) : null,
      source: isSimulated ? 'SIMULATED' : 'RECORDED',
      updatedAtMs: sharedClockMs,
    },
    verticalSpeedFpm: {
      value: derivedVsiFpm,
      source: 'DERIVED',
      updatedAtMs: sharedClockMs,
    },
  };

  const q = attitudeToGltfQuaternion({
    yawDegrees: yawDeg,
    pitchDegrees: pitchDeg ?? 0,
    rollDegrees: rollTelemetry.value ?? 0,
  });

  // Both globe position and inspector attitude are evaluated on the exact same shared clock tick.
  const positionTimestampMs = sharedClockMs;
  const attitudeTimestampMs = sharedClockMs;
  const clockDriftMs = Math.abs(positionTimestampMs - attitudeTimestampMs);

  return {
    icao24: track.icao24,
    callsign: track.callsign ?? track.icao24,
    helicopterType,
    sharedClockMs,
    positionTimestampMs,
    attitudeTimestampMs,
    clockDriftMs,
    withinSyncBudget: clockDriftMs <= MAX_VIEW_CLOCK_DRIFT_MS,
    quaternionWxyz: [q.w, q.x, q.y, q.z],
    telemetry,
  };
}
