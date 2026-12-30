import {
  evaluateInstrumentPanel,
  type HelicopterTypeCode,
  type InstrumentTelemetrySnapshot,
} from './instrumentPanelModel';

interface HelicopterInstrumentPanelProps {
  snapshot: InstrumentTelemetrySnapshot;
  typeCode: HelicopterTypeCode;
  nowMs: number;
}

/**
 * Aviation instrument panel displaying Attitude Indicator, Rotor Tachometer (% Nr), and Vertical
 * Speed Indicator (VSI) with per-type operating limits, explicit SIMULATED/DERIVED/RECORDED tags
 * (HT-ATT-01), and strict > 3 s blanking (HT-ATT-02) (Sub-Task 2.8.4).
 */
export function HelicopterInstrumentPanel({
  snapshot,
  typeCode,
  nowMs,
}: HelicopterInstrumentPanelProps) {
  const panel = evaluateInstrumentPanel(snapshot, typeCode, nowMs);

  const attitudeBlanked = panel.pitch.blanked || panel.roll.blanked;
  const pitchOffsetPx =
    !attitudeBlanked && panel.pitch.displayValue !== null
      ? Math.max(-30, Math.min(30, panel.pitch.displayValue * 1.4))
      : 0;
  const rollDeg = !attitudeBlanked && panel.roll.displayValue !== null ? panel.roll.displayValue : 0;

  return (
    <section className="ht-panel" aria-label="Helicopter instrument panel">
      <div className="ht-toolbar">
        <h2>
          Instruments — {panel.limits.displayName} ({panel.limits.typeCode})
        </h2>
        <span className="ht-muted">
          Nr Limits: {panel.limits.nrLowCautionPercent}%–{panel.limits.nrHighCautionPercent}%
        </span>
      </div>

      {panel.cautions.length > 0 && (
        <div role="alert" className="ht-error-panel" data-testid="instrument-cautions">
          {panel.cautions.map((msg) => (
            <p key={msg}>[!] {msg}</p>
          ))}
        </div>
      )}

      <div
        style={{
          display: 'grid',
          gridTemplateColumns: 'repeat(auto-fit, minmax(190px, 1fr))',
          gap: '0.75rem',
        }}
      >
        {/* 1. Attitude Indicator */}
        <div data-testid="instrument-attitude" className="ht-panel">
          <h3>Attitude Indicator</h3>
          <svg
            viewBox="0 0 120 120"
            width="120"
            height="120"
            role="img"
            aria-label="Artificial horizon attitude indicator"
          >
            <defs>
              <clipPath id="ht-ai-clip">
                <circle cx="60" cy="60" r="54" />
              </clipPath>
            </defs>
            <circle cx="60" cy="60" r="56" fill="#0d1721" stroke="#4f6b85" strokeWidth="2" />
            {attitudeBlanked ? (
              <text
                x="60"
                y="65"
                textAnchor="middle"
                fill="#ff6b6b"
                fontFamily="monospace"
                fontSize="14"
              >
                ATT ---
              </text>
            ) : (
              <g clipPath="url(#ht-ai-clip)">
                <g transform={`translate(60,60) rotate(${-rollDeg}) translate(0,${pitchOffsetPx})`}>
                  <rect x="-90" y="-90" width="180" height="90" fill="#1e5c8a" />
                  <rect x="-90" y="0" width="180" height="90" fill="#6e4726" />
                  <line x1="-90" y1="0" x2="90" y2="0" stroke="#ffffff" strokeWidth="2" />
                </g>
              </g>
            )}
            <line x1="36" y1="60" x2="52" y2="60" stroke="#ffd166" strokeWidth="2.5" />
            <line x1="68" y1="60" x2="84" y2="60" stroke="#ffd166" strokeWidth="2.5" />
            <circle cx="60" cy="60" r="2.5" fill="#ffd166" />
          </svg>
          <p data-testid="readout-pitch">
            Pitch:{' '}
            <strong>
              {panel.pitch.blanked || panel.pitch.displayValue === null
                ? '---'
                : `${panel.pitch.displayValue >= 0 ? '+' : ''}${panel.pitch.displayValue.toFixed(1)}°`}
            </strong>{' '}
            <span className="ht-sub-meta">[{panel.pitch.source}]</span>
          </p>
          <p data-testid="readout-roll">
            Roll:{' '}
            <strong>
              {panel.roll.blanked || panel.roll.displayValue === null
                ? '---'
                : `${panel.roll.displayValue >= 0 ? '+' : ''}${panel.roll.displayValue.toFixed(1)}°`}
            </strong>{' '}
            <span className="ht-sub-meta">[{panel.roll.source}]</span>
          </p>
          <p data-testid="readout-yaw">
            Yaw:{' '}
            <strong>
              {panel.yaw.blanked || panel.yaw.displayValue === null
                ? '---'
                : `${Math.round(panel.yaw.displayValue).toString().padStart(3, '0')}°`}
            </strong>{' '}
            <span className="ht-sub-meta">[{panel.yaw.source}]</span>
          </p>
        </div>

        {/* 2. Rotor Tachometer (% Nr) */}
        <div data-testid="instrument-rotor" className="ht-panel">
          <h3>Rotor Tachometer (Nr)</h3>
          <p data-testid="readout-rotor-nr" style={{ fontSize: '1.5rem', margin: '0.5rem 0' }}>
            <strong>
              {panel.rotorNr.blanked || panel.rotorNr.displayValue === null
                ? '---'
                : `${panel.rotorNr.displayValue.toFixed(1)}%`}
            </strong>
          </p>
          <p>
            Status: <strong data-testid="rotor-status">{panel.rotorStatus}</strong>
          </p>
          <p className="ht-sub-meta">[{panel.rotorNr.source}]</p>
        </div>

        {/* 3. Vertical Speed Indicator (VSI) */}
        <div data-testid="instrument-vsi" className="ht-panel">
          <h3>Vertical Speed (VSI)</h3>
          <p data-testid="readout-vsi" style={{ fontSize: '1.5rem', margin: '0.5rem 0' }}>
            <strong>
              {panel.verticalSpeed.blanked || panel.verticalSpeed.displayValue === null
                ? '---'
                : `${panel.verticalSpeed.displayValue >= 0 ? '+' : ''}${Math.round(panel.verticalSpeed.displayValue)} fpm`}
            </strong>
          </p>
          <p className="ht-muted">Limit: ±{panel.limits.maxVerticalSpeedFpm} fpm</p>
          <p className="ht-sub-meta">[{panel.verticalSpeed.source}]</p>
        </div>
      </div>
    </section>
  );
}
