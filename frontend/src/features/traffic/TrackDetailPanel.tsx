import { useState } from 'react';
import type { TrackView } from '../../api/generated/model';
import {
  formatAltitudeFeet,
  formatDegreesTrue,
  formatPositionQuality,
  formatSpeedKnots,
  formatUtcIso,
  formatWgs84Position,
} from '../../shared/aviationFormat';
import { IdentityPanel } from '../identity/IdentityPanel';
import { EmergencySquawkBadge, FreshnessBadge, ProvenanceBadge } from './FreshnessBadge';

interface TrackDetailPanelProps {
  track: TrackView | null;
  onIdentityChanged: () => void;
}

/**
 * Aircraft detail panel displaying the full telemetry data block, source, provenance, data age,
 * and UTC timestamps formatted through {@code aviationFormat.ts} (Sub-Tasks 1.5.4, 1.5.5 & 3.3.2).
 */
export function TrackDetailPanel({ track, onIdentityChanged }: TrackDetailPanelProps) {
  const [operatorId, setOperatorId] = useState('');

  if (!track) {
    return (
      <aside className="ht-detail-panel" aria-label="Aircraft detail">
        <h2>Aircraft Detail</h2>
        <p className="ht-muted">No aircraft selected, or it is no longer in the list. Select one to inspect its telemetry.</p>
      </aside>
    );
  }

  return (
    <aside className="ht-detail-panel" aria-label="Aircraft detail">
      <div className="ht-detail-header">
        <div>
          <h2>{track.callsign ?? track.icao24}</h2>
          <p className="ht-muted">
            ICAO24 <code>{track.icao24}</code> · {track.aircraftClass} (
            {track.classificationConfidence}) · Track {track.systemTrackNumber}
          </p>
        </div>
        <FreshnessBadge track={track} />
      </div>

      {track.emergencySquawk && (
        <div className="ht-detail-alert">
          <EmergencySquawkBadge
            squawk={track.squawk}
            emergencySquawk={track.emergencySquawk}
          />
        </div>
      )}

      <IdentityPanel
        key={`${track.systemTrackNumber}/${track.icao24}`}
        track={track}
        operatorId={operatorId}
        onOperatorIdChange={setOperatorId}
        onChanged={onIdentityChanged}
      />

      <dl className="ht-detail-grid">
        <div>
          <dt>Source</dt>
          <dd>
            <ProvenanceBadge provenance={track.provenance} sourceId={track.sourceId} />
          </dd>
        </div>
        <div>
          <dt>Squawk</dt>
          <dd>
            <code>{track.squawk ?? '—'}</code>
          </dd>
        </div>
        <div>
          <dt>Position (WGS-84)</dt>
          <dd>
            <code>{formatWgs84Position(track.latitude, track.longitude)}</code>
          </dd>
        </div>
        <div>
          <dt>Fused Position Quality (95%)</dt>
          <dd>
            {formatPositionQuality(track.fused)}
            {track.fused && track.fused.sensors.length > 0 && (
              <span className="ht-sub-meta"> · {track.fused.sensors.join(' + ')}</span>
            )}
          </dd>
        </div>
        <div>
          <dt>Flight State</dt>
          <dd>{track.onGround ? 'ON GROUND' : 'AIRBORNE'}</dd>
        </div>
        <div>
          <dt>Pressure Altitude (1013.25 hPa)</dt>
          <dd>{formatAltitudeFeet(track.pressureAltitudeFeet)}</dd>
        </div>
        <div>
          <dt>Geometric Altitude (WGS-84)</dt>
          <dd>{formatAltitudeFeet(track.geometricAltitudeFeet)}</dd>
        </div>
        <div>
          <dt>Ground Speed</dt>
          <dd>{formatSpeedKnots(track.groundSpeedKnots)}</dd>
        </div>
        <div>
          <dt>True Track</dt>
          <dd>{formatDegreesTrue(track.trueTrackDegrees)}</dd>
        </div>
        <div>
          <dt>Time of Applicability (UTC)</dt>
          <dd>
            <code>{formatUtcIso(track.timeOfApplicability)}</code>
          </dd>
        </div>
        <div>
          <dt>Time of Receipt (UTC)</dt>
          <dd>
            <code>{formatUtcIso(track.timeOfReceipt)}</code>
          </dd>
        </div>
      </dl>
    </aside>
  );
}
