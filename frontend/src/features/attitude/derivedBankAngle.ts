import type { TimestampedTelemetryValue } from './instrumentPanelModel';

/** Standard gravity (m/s^2) per ISO 80000-3. */
export const STANDARD_GRAVITY_MPS2 = 9.80665;

/** Exact knots-to-m/s conversion (1 NM = 1,852 m). */
export const KNOTS_TO_MPS = 1852 / 3600;

const DEG_TO_RAD = Math.PI / 180;
const RAD_TO_DEG = 180 / Math.PI;

/** Result of deriving bank angle when no direct attitude sensor is available (Sub-Task 2.8.5). */
export interface DerivedBankResult {
  readonly bankAngleDegrees: number;
  readonly source: 'DERIVED';
  readonly turnRateDegPerSec: number;
  readonly groundSpeedKnots: number;
}

/**
 * Estimates coordinated-turn bank angle in degrees from ground speed (knots) and turn rate
 * (degrees/second):
 *
 *   phi = atan(v * omega / g)
 *
 * Positive turn rate (right turn) produces positive bank (right side down); negative turn rate
 * (left turn) produces negative bank (left side down). Always labelled {@code DERIVED} (HT-ATT-01).
 */
export function deriveBankAngleFromKnots(
  groundSpeedKnots: number,
  turnRateDegPerSec: number
): DerivedBankResult {
  if (!Number.isFinite(groundSpeedKnots) || groundSpeedKnots <= 0 || !Number.isFinite(turnRateDegPerSec)) {
    return {
      bankAngleDegrees: 0,
      source: 'DERIVED',
      turnRateDegPerSec: Number.isFinite(turnRateDegPerSec) ? turnRateDegPerSec : 0,
      groundSpeedKnots: Number.isFinite(groundSpeedKnots) && groundSpeedKnots > 0 ? groundSpeedKnots : 0,
    };
  }

  const speedMps = groundSpeedKnots * KNOTS_TO_MPS;
  const omegaRadPerSec = turnRateDegPerSec * DEG_TO_RAD;
  const bankRad = Math.atan((speedMps * omegaRadPerSec) / STANDARD_GRAVITY_MPS2);

  return {
    bankAngleDegrees: bankRad * RAD_TO_DEG,
    source: 'DERIVED',
    turnRateDegPerSec,
    groundSpeedKnots,
  };
}

/**
 * Computes signed shortest-arc turn rate (deg/s) between two consecutive ADS-B track reports,
 * properly wrapping across 360°/000° North.
 */
export function estimateTurnRateDegPerSec(
  previousTrackDegrees: number,
  previousTimeMs: number,
  currentTrackDegrees: number,
  currentTimeMs: number
): number {
  const dtSeconds = (currentTimeMs - previousTimeMs) / 1000;
  if (!Number.isFinite(dtSeconds) || dtSeconds <= 0) {
    return 0;
  }
  let delta = (currentTrackDegrees - previousTrackDegrees) % 360;
  if (delta > 180) {
    delta -= 360;
  } else if (delta < -180) {
    delta += 360;
  }
  return delta / dtSeconds;
}

/**
 * Produces a {@link TimestampedTelemetryValue} explicitly tagged {@code DERIVED} for direct
 * display on {@link HelicopterInstrumentPanel} when ADS-B supplies no attitude channel.
 */
export function buildDerivedRollTelemetry(
  groundSpeedKnots: number,
  turnRateDegPerSec: number,
  updatedAtMs: number
): TimestampedTelemetryValue {
  const derived = deriveBankAngleFromKnots(groundSpeedKnots, turnRateDegPerSec);
  return {
    value: derived.bankAngleDegrees,
    source: derived.source,
    updatedAtMs,
  };
}
