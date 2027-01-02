import { useState } from 'react';
import { acknowledgeAlert, clearAlert, terrainWarnings } from '../../api/generated/helitrack';
import type {
  TerrainWarning,
  TerrainWarningGapReason,
  TerrainWarningKind,
  TerrainWarningStatus,
} from '../../api/generated/model';
import { useCurrentStatus, type StatusView } from '../alerting/useCurrentStatus';

type TerrainWarningsView = StatusView<TerrainWarningStatus>;

const KIND_TEXT: Record<TerrainWarningKind, string> = {
  TERRAIN: 'terrain',
  SINK_RATE: 'sink rate',
  OBSTACLE: 'obstacle',
  AIRSPEED: 'airspeed',
  LOW_HEIGHT: 'low height',
};

const GAP_TEXT: Record<TerrainWarningGapReason, string> = {
  NO_TERRAIN: 'ground height unknown below or ahead',
  TOO_OLD: 'last position or height too old',
  NO_HEIGHT: 'no height above sea level',
  NO_VERTICAL_RATE: 'climb or sink rate not reported',
  NO_WIND: 'wind unknown, so a loss of airspeed is not noticed',
};

/** Terrain warnings for every page (Sub-Task 3.4.3). */
export function TerrainWarnings() {
  return <TerrainWarningsBar view={useCurrentStatus(terrainWarnings)} />;
}

/**
 * Open warnings, and how far the aircraft are watched at all. Always says that the warnings are
 * advisory and not for navigation (HT-TWS-03).
 */
export function TerrainWarningsBar({ view }: { view: TerrainWarningsView | undefined }) {
  const [operatorId, setOperatorId] = useState('');
  const [error, setError] = useState<string | null>(null);
  const warnings = view?.status?.warnings ?? [];

  const send = async (action: Promise<{ status: number }>) => {
    try {
      const { status } = await action;
      setError(status === 200 ? null : 'The alert was not changed. It may be closed already.');
    } catch {
      setError('The server did not answer. The alert may not have been changed.');
    }
  };

  return (
    <section className="ht-terrain" aria-label="Terrain warnings">
      <Summary view={view} />
      <div role="alert">
        {view && !view.current && (
          <p className="ht-terrain-warning">
            [ERROR] Terrain warnings are not available
            {warnings.length > 0 && '. These are the last known ones'}
          </p>
        )}
        {warnings.length > 0 && (
          <ul aria-label="Open terrain warnings">
            {warnings.map((warning) => (
              <li
                key={warning.alertId}
                className={
                  warning.level === 'WARNING' ? 'ht-terrain-warning' : 'ht-terrain-caution'
                }
              >
                <span aria-hidden="true">{warning.level === 'WARNING' ? '▲▲' : '▲'} </span>
                <strong>
                  {warning.level} {warning.callsign ?? warning.icao24}
                </strong>{' '}
                [{warning.provenance}] · {warning.reason}{' '}
                <Situation warning={warning} />
                {warning.acknowledged ? (
                  <span> · Acknowledged</span>
                ) : (
                  <button
                    type="button"
                    className="ht-button"
                    aria-label={`Acknowledge ${nameOf(warning)}`}
                    disabled={operatorId.trim() === ''}
                    onClick={() => void send(acknowledgeAlert(warning.alertId, { operatorId }))}
                  >
                    Acknowledge
                  </button>
                )}
                {warning.state !== 'ACTIVE' && (
                  <button
                    type="button"
                    className="ht-button"
                    aria-label={`Clear ${nameOf(warning)}`}
                    onClick={() => void send(clearAlert(warning.alertId))}
                  >
                    Clear
                  </button>
                )}
              </li>
            ))}
          </ul>
        )}
        {error && <p className="ht-terrain-warning">[!] {error}</p>}
      </div>
      {warnings.some((warning) => !warning.acknowledged) && (
        <label className="ht-filter-field">
          <span>Operator (required to acknowledge)</span>
          <input
            value={operatorId}
            maxLength={64}
            onChange={(event) => setOperatorId(event.target.value)}
          />
        </label>
      )}
    </section>
  );
}

/** One aircraft can have several alerts, so its callsign alone does not name one. */
function nameOf(warning: TerrainWarning): string {
  const aircraft = warning.callsign ?? warning.icao24;
  return `${KIND_TEXT[warning.kind]} ${warning.level.toLowerCase()} for ${aircraft}`;
}

function Summary({ view }: { view: TerrainWarningsView | undefined }) {
  const status = view?.current ? view.status : null;
  const gaps = status?.gaps ?? [];
  return (
    <div className="ht-terrain-summary">
      <span>
        <strong>Terrain warnings</strong>{' '}
        {status &&
          (status.terrainLoaded
            ? '[ON] '
            : '[NORTH SEA ONLY] No terrain is loaded, so land is not checked · ')}
        {status &&
          `${status.watched} of ${status.watched + gaps.length} airborne aircraft watched`}
        {status && !status.obstaclesKnown && ' · [!] Wind turbines not available'}
        {' · '}Advisory only, not for navigation
      </span>
      {gaps.length > 0 && (
        <details>
          <summary>Not watched, or only in part ({gaps.length})</summary>
          <ul>
            {gaps.map((gap) => (
              <li key={`${gap.provenance}-${gap.icao24}`}>
                {gap.callsign ?? gap.icao24} [{gap.provenance}]: {GAP_TEXT[gap.gap]}
              </li>
            ))}
          </ul>
        </details>
      )}
    </div>
  );
}

/** The seconds change all the time, so a screen reader must not read them out again and again. */
function Situation({ warning }: { warning: TerrainWarning }) {
  if (warning.state === 'NO_DATA') {
    return <em>No current data. Clear it only when the crew has confirmed.</em>;
  }
  if (warning.state === 'ENDED') {
    return <em>The danger seems to be over. Confirm with the crew, then clear it.</em>;
  }
  return warning.secondsLeft === null ? null : (
    <strong aria-hidden="true">Now: {Math.round(warning.secondsLeft)} s</strong>
  );
}
