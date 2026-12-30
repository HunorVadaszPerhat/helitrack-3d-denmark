import type { FC } from 'react';
import {
  buildSparklinePoints,
  type InvestigationCase,
  type TelemetryPoint,
} from './investigationModel';

export interface InvestigationWorkspacePanelProps {
  readonly investigationCase: InvestigationCase;
  readonly onJumpToTimestamp?: (isoTimestamp: string) => void;
  readonly onSaveCase?: (kase: InvestigationCase) => void;
}

/**
 * Incident investigation workspace panel displaying an unmistakable REPLAY banner (HT-RPL-02),
 * bookmarks, investigator notes, WGS-84 distance measurements, and altitude/speed over time
 * charts (Sub-Task 3.1.4).
 */
export const InvestigationWorkspacePanel: FC<InvestigationWorkspacePanelProps> = ({
  investigationCase,
  onJumpToTimestamp,
  onSaveCase,
}) => {
  const activeSubject = investigationCase.selectedSubjectId;
  const series: readonly TelemetryPoint[] =
    (activeSubject ? investigationCase.telemetryBySubject[activeSubject] : undefined) ?? [];
  const altPoints = buildSparklinePoints(
    series.map((p) => p.altitudeFeet),
    260,
    72,
  );
  const spdPoints = buildSparklinePoints(
    series.map((p) => p.groundSpeedKnots),
    260,
    72,
  );

  return (
    <aside
      aria-label="Investigation Workspace"
      style={{
        background: '#111827',
        color: '#f9fafb',
        border: '2px solid #f59e0b',
        borderRadius: 8,
        padding: 12,
        fontFamily: 'system-ui, sans-serif',
        fontSize: 13,
      }}
    >
      {/* HT-RPL-02: unmistakable non-live banner */}
      <div
        role="status"
        style={{
          background: '#b45309',
          color: '#fffbeb',
          fontWeight: 700,
          padding: '6px 10px',
          borderRadius: 4,
          marginBottom: 10,
          display: 'flex',
          justifyContent: 'space-between',
          alignItems: 'center',
        }}
      >
        <span>REPLAY / INVESTIGATION MODE — NOT LIVE TRAFFIC</span>
        <span>
          {investigationCase.replayMode} · {investigationCase.savedPlaybackSpeed}×
        </span>
      </div>

      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 8 }}>
        <div>
          <strong>{investigationCase.title}</strong>
          <div style={{ fontSize: 11, color: '#9ca3af' }}>
            Case {investigationCase.caseId} · Clock {investigationCase.savedClockTime}
          </div>
        </div>
        {onSaveCase && (
          <button
            type="button"
            onClick={() => onSaveCase(investigationCase)}
            style={{
              background: '#2563eb',
              color: '#ffffff',
              border: 'none',
              borderRadius: 4,
              padding: '4px 10px',
              cursor: 'pointer',
            }}
          >
            Save case
          </button>
        )}
      </div>

      <section style={{ marginBottom: 10 }}>
        <h4 style={{ margin: '0 0 4px 0' }}>Bookmarks ({investigationCase.bookmarks.length})</h4>
        <ul style={{ margin: 0, paddingLeft: 16 }}>
          {investigationCase.bookmarks.map((bm) => (
            <li key={bm.id}>
              <button
                type="button"
                onClick={() => onJumpToTimestamp?.(bm.timestamp)}
                style={{
                  background: 'none',
                  border: 'none',
                  color: '#93c5fd',
                  cursor: 'pointer',
                  padding: 0,
                  textDecoration: 'underline',
                }}
              >
                [{bm.category}] {bm.label} ({bm.timestamp})
              </button>
            </li>
          ))}
        </ul>
      </section>

      <section style={{ marginBottom: 10 }}>
        <h4 style={{ margin: '0 0 4px 0' }}>Notes ({investigationCase.notes.length})</h4>
        <ul style={{ margin: 0, paddingLeft: 16 }}>
          {investigationCase.notes.map((n) => (
            <li key={n.id}>
              <strong>{n.author}</strong> ({n.timestamp}): {n.text}
            </li>
          ))}
        </ul>
      </section>

      <section style={{ marginBottom: 10 }}>
        <h4 style={{ margin: '0 0 4px 0' }}>
          Distance measurements ({investigationCase.measurements.length})
        </h4>
        <ul style={{ margin: 0, paddingLeft: 16 }}>
          {investigationCase.measurements.map((m) => (
            <li key={m.id}>
              {m.label}: {m.horizontalNm.toFixed(2)} NM ({Math.round(m.horizontalMetres)} m),{' '}
              {m.initialBearingDeg.toFixed(1)}° T, Δalt {Math.round(m.verticalFeet)} ft
            </li>
          ))}
        </ul>
      </section>

      <section>
        <h4 style={{ margin: '0 0 4px 0' }}>
          Altitude &amp; Speed over time {activeSubject ? `(${activeSubject})` : ''}
        </h4>
        <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 8 }}>
          <div>
            <div style={{ fontSize: 11, color: '#9ca3af' }}>Altitude (ft)</div>
            <svg width={260} height={72} style={{ background: '#1f2937', borderRadius: 4 }}>
              {altPoints && (
                <polyline fill="none" stroke="#38bdf8" strokeWidth={2} points={altPoints} />
              )}
            </svg>
          </div>
          <div>
            <div style={{ fontSize: 11, color: '#9ca3af' }}>Ground Speed (kt)</div>
            <svg width={260} height={72} style={{ background: '#1f2937', borderRadius: 4 }}>
              {spdPoints && (
                <polyline fill="none" stroke="#34d399" strokeWidth={2} points={spdPoints} />
              )}
            </svg>
          </div>
        </div>
      </section>
    </aside>
  );
};
