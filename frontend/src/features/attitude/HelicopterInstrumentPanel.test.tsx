import { cleanup, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it } from 'vitest';
import { HelicopterInstrumentPanel } from './HelicopterInstrumentPanel';
import {
  evaluateInstrumentPanel,
  type InstrumentTelemetrySnapshot,
} from './instrumentPanelModel';

function makeFreshSnapshot(nowMs: number, nrPercent = 100.0): InstrumentTelemetrySnapshot {
  return {
    pitchDegrees: { value: 6.5, source: 'SIMULATED', updatedAtMs: nowMs - 200 },
    rollDegrees: { value: 18.2, source: 'DERIVED', updatedAtMs: nowMs - 200 },
    yawDegrees: { value: 275.0, source: 'RECORDED', updatedAtMs: nowMs - 200 },
    rotorNrPercent: { value: nrPercent, source: 'SIMULATED', updatedAtMs: nowMs - 200 },
    verticalSpeedFpm: { value: -350, source: 'RECORDED', updatedAtMs: nowMs - 200 },
  };
}

describe('Helicopter instrument panel (Sub-Task 2.8.4, HT-ATT-01, HT-ATT-02)', () => {
  afterEach(() => {
    cleanup();
  });

  it('triggers a visible low-rotor-speed caution when Nr falls below the configured per-type limit', () => {
    const nowMs = 100_000;
    // AW139 low-Nr caution threshold is 95%; 92.0% must trigger CAUTION_LOW_NR.
    const lowNrSnapshot = makeFreshSnapshot(nowMs, 92.0);
    render(<HelicopterInstrumentPanel snapshot={lowNrSnapshot} typeCode="AW139" nowMs={nowMs} />);

    expect(screen.getByTestId('rotor-status').textContent).toBe('CAUTION_LOW_NR');
    const alertBox = screen.getByTestId('instrument-cautions');
    expect(alertBox.textContent).toContain('LOW ROTOR RPM CAUTION');
    expect(alertBox.textContent).toContain('92.0%');

    // Per-type limits: 95.5% is NORMAL for AW139 (95% limit) but CAUTION_LOW_NR for S92 (96% limit).
    const borderline = makeFreshSnapshot(nowMs, 95.5);
    expect(evaluateInstrumentPanel(borderline, 'AW139', nowMs).rotorStatus).toBe('NORMAL');
    expect(evaluateInstrumentPanel(borderline, 'S92', nowMs).rotorStatus).toBe('CAUTION_LOW_NR');
  });

  it('labels every instrument value as SIMULATED, DERIVED, or RECORDED (HT-ATT-01)', () => {
    const nowMs = 100_000;
    render(
      <HelicopterInstrumentPanel
        snapshot={makeFreshSnapshot(nowMs, 100.0)}
        typeCode="AW139"
        nowMs={nowMs}
      />
    );

    expect(screen.getByTestId('readout-pitch').textContent).toContain('[SIMULATED]');
    expect(screen.getByTestId('readout-roll').textContent).toContain('[DERIVED]');
    expect(screen.getByTestId('readout-yaw').textContent).toContain('[RECORDED]');
    expect(screen.getByTestId('instrument-rotor').textContent).toContain('[SIMULATED]');
    expect(screen.getByTestId('instrument-vsi').textContent).toContain('[RECORDED]');
  });

  it('blanks stale values (never holds the last value) when a source is older than 3 s (HT-ATT-02)', () => {
    const t0 = 100_000;
    const snapshot = makeFreshSnapshot(t0, 98.4);

    // Advance clock 3,200 ms past t0 (source age is 3,400 ms > 3,000 ms).
    const staleNowMs = t0 + 3200;
    render(<HelicopterInstrumentPanel snapshot={snapshot} typeCode="AW139" nowMs={staleNowMs} />);

    expect(screen.getByTestId('readout-pitch').textContent).toContain('---');
    expect(screen.getByTestId('readout-pitch').textContent).not.toContain('6.5');

    expect(screen.getByTestId('readout-roll').textContent).toContain('---');
    expect(screen.getByTestId('readout-roll').textContent).not.toContain('18.2');

    expect(screen.getByTestId('readout-rotor-nr').textContent).toBe('---');
    expect(screen.getByTestId('rotor-status').textContent).toBe('BLANK');

    expect(screen.getByTestId('readout-vsi').textContent).toBe('---');
  });
});
