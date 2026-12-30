import { useState } from 'react';
import { HelicopterInstrumentPanel } from './HelicopterInstrumentPanel';
import type { HelicopterTypeCode } from './instrumentPanelModel';
import {
  MAX_VIEW_CLOCK_DRIFT_MS,
  type LinkedHelicopterState,
} from './linkedViewSync';

interface LinkedAttitudeInspectorProps {
  linkedState: LinkedHelicopterState;
  nowMs: number;
  onClose: () => void;
}

/**
 * Linked 3D helicopter attitude & instrument inspector panel opened directly from the 3D globe on
 * the same shared clock (Sub-Task 2.8.6; HT-ATT-01, HT-ATT-02, HT-ATT-03).
 */
export function LinkedAttitudeInspector({
  linkedState,
  nowMs,
  onClose,
}: LinkedAttitudeInspectorProps) {
  const [typeCode, setTypeCode] = useState<HelicopterTypeCode>(linkedState.helicopterType);
  const [w, x, y, z] = linkedState.quaternionWxyz;

  return (
    <aside
      className="ht-panel"
      aria-label="Linked 3D helicopter attitude inspector"
      data-testid="linked-attitude-inspector"
    >
      <div className="ht-toolbar">
        <div>
          <h2>
            Attitude Inspector — {linkedState.callsign} ({linkedState.icao24})
          </h2>
          <p className="ht-muted" data-testid="linked-clock-sync">
            Shared Clock: <code>{new Date(linkedState.sharedClockMs).toISOString()}</code> · Sync
            drift: <strong>{linkedState.clockDriftMs} ms</strong> (limit ≤{' '}
            {MAX_VIEW_CLOCK_DRIFT_MS} ms) · Quaternion:{' '}
            <code>
              ({w.toFixed(3)}, {x.toFixed(3)}, {y.toFixed(3)}, {z.toFixed(3)})
            </code>
          </p>
        </div>
        <div className="ht-filters">
          <label className="ht-muted">
            Type:{' '}
            <select
              aria-label="Helicopter type limits"
              value={typeCode}
              onChange={(e) => setTypeCode(e.target.value as HelicopterTypeCode)}
            >
              <option value="AW139">AW139</option>
              <option value="S92">S92</option>
              <option value="H145">H145</option>
            </select>
          </label>
          <button
            type="button"
            className="ht-status ht-status-fresh"
            onClick={onClose}
            aria-label="Close attitude inspector"
          >
            [CLOSE INSPECTOR]
          </button>
        </div>
      </div>

      <HelicopterInstrumentPanel
        snapshot={linkedState.telemetry}
        typeCode={typeCode}
        nowMs={nowMs}
      />
    </aside>
  );
}
