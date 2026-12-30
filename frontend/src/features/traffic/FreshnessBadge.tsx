import type { DataProvenance, TrackView } from '../../api/generated/model';
import { formatDataAge } from '../../shared/aviationFormat';
import { isTrackStale } from './trackSorting';

interface FreshnessBadgeProps {
  track: Pick<TrackView, 'dataAgeSeconds' | 'freshness'>;
}

/**
 * Displays track age and freshness using both an SVG icon and explicit text ("STALE" or "FRESH"),
 * never colour alone (Sub-Task 1.5.4, HT-HMI-01, HT-HMI-02).
 */
export function FreshnessBadge({ track }: FreshnessBadgeProps) {
  const stale = isTrackStale(track);

  return (
    <span
      className={stale ? 'ht-status ht-status-stale' : 'ht-status ht-status-fresh'}
      data-stale={stale ? 'true' : 'false'}
    >
      {stale ? (
        <svg
          className="ht-icon"
          viewBox="0 0 16 16"
          width="14"
          height="14"
          aria-hidden="true"
          data-testid="stale-icon"
        >
          <path
            d="M8 1.5 14.8 14H1.2L8 1.5Zm0 4.2v4.1m0 1.8v.9"
            fill="none"
            stroke="currentColor"
            strokeWidth="1.5"
            strokeLinecap="round"
            strokeLinejoin="round"
          />
        </svg>
      ) : (
        <svg
          className="ht-icon"
          viewBox="0 0 16 16"
          width="14"
          height="14"
          aria-hidden="true"
          data-testid="fresh-icon"
        >
          <circle cx="8" cy="8" r="6" fill="none" stroke="currentColor" strokeWidth="1.5" />
          <path
            d="M5.2 8.2 7.1 10.1 11 6.1"
            fill="none"
            stroke="currentColor"
            strokeWidth="1.5"
            strokeLinecap="round"
            strokeLinejoin="round"
          />
        </svg>
      )}
      <span className="ht-status-label">{stale ? 'STALE' : 'FRESH'}</span>
      <span className="ht-status-age">{formatDataAge(track.dataAgeSeconds)}</span>
    </span>
  );
}

interface ProvenanceBadgeProps {
  provenance: DataProvenance;
  sourceId: string;
}

/**
 * Displays both the provenance tag (SIMULATED / LIVE / REPLAY) with an explicit icon and the
 * concrete source identifier (HT-HMI-01, HT-HMI-02, HT-SIM-02).
 */
export function ProvenanceBadge({ provenance, sourceId }: ProvenanceBadgeProps) {
  const tagClass =
    provenance === 'SIMULATED'
      ? 'ht-prov ht-prov-sim'
      : provenance === 'LIVE'
        ? 'ht-prov ht-prov-live'
        : 'ht-prov ht-prov-replay';

  return (
    <span className="ht-source-cell">
      <span className={tagClass}>
        <span aria-hidden="true">{provenance === 'SIMULATED' ? '◆ ' : provenance === 'LIVE' ? '● ' : '↺ '}</span>
        {provenance}
      </span>
      <span className="ht-source-id">{sourceId}</span>
    </span>
  );
}

interface EmergencySquawkBadgeProps {
  squawk: string | null;
  emergencySquawk: boolean;
}

/** Flags ICAO emergency squawk codes (7500/7600/7700) by icon and text, never colour alone. */
export function EmergencySquawkBadge({ squawk, emergencySquawk }: EmergencySquawkBadgeProps) {
  if (!emergencySquawk || !squawk) {
    return null;
  }
  return (
    <span className="ht-status ht-status-emerg" role="status">
      <span aria-hidden="true">[!] </span>
      EMERG {squawk}
    </span>
  );
}
