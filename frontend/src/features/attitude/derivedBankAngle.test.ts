import { describe, expect, it } from 'vitest';
import {
  buildDerivedRollTelemetry,
  deriveBankAngleFromKnots,
  estimateTurnRateDegPerSec,
} from './derivedBankAngle';

describe('Derived bank angle from speed and turn rate (Sub-Task 2.8.5, HT-ATT-01)', () => {
  it('computes 18.2° (within 0.5°) for a 120 kt rate-one (3°/s) turn and labels it DERIVED', () => {
    const rightTurn = deriveBankAngleFromKnots(120, 3.0);
    expect(rightTurn.source).toBe('DERIVED');
    expect(Math.abs(rightTurn.bankAngleDegrees - 18.2)).toBeLessThanOrEqual(0.5);
    expect(rightTurn.bankAngleDegrees).toBeGreaterThan(0);

    const leftTurn = deriveBankAngleFromKnots(120, -3.0);
    expect(leftTurn.source).toBe('DERIVED');
    expect(Math.abs(leftTurn.bankAngleDegrees + 18.2)).toBeLessThanOrEqual(0.5);
    expect(leftTurn.bankAngleDegrees).toBeLessThan(0);

    // Straight flight or hover produces 0° bank.
    expect(deriveBankAngleFromKnots(120, 0).bankAngleDegrees).toBe(0);
    expect(deriveBankAngleFromKnots(0, 3.0).bankAngleDegrees).toBe(0);
  });

  it('estimates turn rate across 355° -> 010° North wrap and produces DERIVED telemetry channel', () => {
    // 15° right turn over 5 s = +3.0°/s.
    const turnRate = estimateTurnRateDegPerSec(355, 10_000, 10, 15_000);
    expect(turnRate).toBeCloseTo(3.0, 6);

    const telemetry = buildDerivedRollTelemetry(120, turnRate, 15_000);
    expect(telemetry.source).toBe('DERIVED');
    expect(telemetry.updatedAtMs).toBe(15_000);
    expect(telemetry.value).not.toBeNull();
    expect(Math.abs((telemetry.value ?? 0) - 18.2)).toBeLessThanOrEqual(0.5);
  });
});
