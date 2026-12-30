import type { TrackView } from '../../api/generated/model';
import { EmergencySquawkBadge, FreshnessBadge, ProvenanceBadge } from './FreshnessBadge';

interface TrackDetailPanelProps {
  track: TrackView | null;
}

/**
 * Aircraft detail panel displaying the full telemetry data block, source, provenance, data age,
 * and UTC timestamps for one selected track (Sub-Task 1.5.4, HT-HMI-01, HT-HMI-02).
 */
export function TrackDetailPanel({ track }: TrackDetailPanelProps) {
  if (!track) {
    return (
      <aside className="ht-detail-panel" aria-label="Aircraft detail">
        <h2>Aircraft Detail</h2>
        <p className="ht-muted">Select a track from the traffic list to inspect its telemetry.</p>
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
            {track.classificationConfidence})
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
            <code>
              {track.latitude.toFixed(4)}°, {track.longitude.toFixed(4)}°
            </code>
          </dd>
        </div>
        <div>
          <dt>Flight State</dt>
          <dd>{track.onGround ? 'ON GROUND' : 'AIRBORNE'}</dd>
        </div>
        <div>
          <dt>Pressure Altitude (1013.25 hPa)</dt>
          <dd>
            {track.pressureAltitudeFeet !== null
              ? `${Math.round(track.pressureAltitudeFeet)} ft`
              : '—'}
          </dd>
        </div>
        <div>
          <dt>Geometric Altitude (WGS-84)</dt>
          <dd>
            {track.geometricAltitudeFeet !== null
              ? `${Math.round(track.geometricAltitudeFeet)} ft`
              : '—'}
          </dd>
        </div>
        <div>
          <dt>Ground Speed</dt>
          <dd>
            {track.groundSpeedKnots !== null ? `${Math.round(track.groundSpeedKnots)} kt` : '—'}
          </dd>
        </div>
        <div>
          <dt>True Track</dt>
          <dd>
            {track.trueTrackDegrees !== null
              ? `${String(Math.round(track.trueTrackDegrees) % 360).padStart(3, '0')}° T`
              : '—'}
          </dd>
        </div>
        <div>
          <dt>Time of Applicability (UTC)</dt>
          <dd>
            <code>{track.timeOfApplicability}</code>
          </dd>
        </div>
        <div>
          <dt>Time of Receipt (UTC)</dt>
          <dd>
            <code>{track.timeOfReceipt}</code>
          </dd>
        </div>
      </dl>
    </aside>
  );
}
