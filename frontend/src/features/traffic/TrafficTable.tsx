import type { TrackView } from '../../api/generated/model';
import { formatAltitudeFeet, formatSpeedKnots } from '../../shared/aviationFormat';
import { withLabel } from '../../shared/releaseLabel';
import { IdentityBadge } from '../identity/IdentityBadge';
import { EmergencySquawkBadge, FreshnessBadge, ProvenanceBadge } from './FreshnessBadge';
import {
  isTrackStale,
  trackKey,
  type SortDirection,
  type TrafficSortColumn,
} from './trackSorting';

interface TrafficTableProps {
  tracks: readonly TrackView[];
  sortColumn: TrafficSortColumn;
  sortDirection: SortDirection;
  selectedKey: string | null;
  onSort: (column: TrafficSortColumn) => void;
  onSelect: (track: TrackView) => void;
}

const COLUMNS: readonly { key: TrafficSortColumn; label: string }[] = [
  { key: 'callsign', label: 'Callsign' },
  { key: 'identity', label: 'Identity' },
  { key: 'aircraftClass', label: 'Type' },
  { key: 'pressureAltitudeFeet', label: 'Altitude (ft)' },
  { key: 'groundSpeedKnots', label: 'Speed (kt)' },
  { key: 'sourceId', label: 'Source' },
  { key: 'dataAgeSeconds', label: 'Data Age' },
];

/**
 * Accessible, sortable operator traffic table displaying callsign, identity, type, altitude, speed, source,
 * and data age with icon + text freshness indicators (Sub-Task 1.5.4, HT-HMI-01, HT-HMI-02).
 */
export function TrafficTable({
  tracks,
  sortColumn,
  sortDirection,
  selectedKey,
  onSort,
  onSelect,
}: TrafficTableProps) {
  return (
    <div className="ht-table-wrap">
      <table className="ht-table">
        <caption className="ht-sr-only">Active aircraft tracks in Danish airspace</caption>
        <thead>
          <tr>
            {COLUMNS.map((col) => {
              const isSorted = sortColumn === col.key;
              const ariaSort = isSorted
                ? sortDirection === 'asc'
                  ? 'ascending'
                  : 'descending'
                : 'none';
              return (
                <th key={col.key} scope="col" aria-sort={ariaSort}>
                  <button
                    type="button"
                    className="ht-sort-button"
                    onClick={() => onSort(col.key)}
                  >
                    <span>{col.label}</span>
                    <span className="ht-sort-indicator" aria-hidden="true">
                      {isSorted ? (sortDirection === 'asc' ? ' ▲' : ' ▼') : ' ⇅'}
                    </span>
                  </button>
                </th>
              );
            })}
          </tr>
        </thead>
        <tbody>
          {tracks.length === 0 ? (
            <tr>
              <td colSpan={COLUMNS.length} className="ht-empty-row">
                No tracks match the current filters.
              </td>
            </tr>
          ) : (
            tracks.map((track) => {
              const key = trackKey(track);
              const selected = key === selectedKey;
              const stale = isTrackStale(track);
              return (
                <tr
                  key={key}
                  className={[
                    'ht-row',
                    selected ? 'ht-row-selected' : '',
                    stale ? 'ht-row-stale' : '',
                  ]
                    .filter(Boolean)
                    .join(' ')}
                  aria-selected={selected}
                  tabIndex={0}
                  onClick={() => onSelect(track)}
                  onKeyDown={(event) => {
                    if (event.key === 'Enter' || event.key === ' ') {
                      event.preventDefault();
                      onSelect(track);
                    }
                  }}
                >
                  <td>
                    <div className="ht-callsign-cell">
                      <strong>{withLabel(track.callsign ?? '—', track.label)}</strong>
                      <span className="ht-icao">{track.icao24}</span>
                      <EmergencySquawkBadge
                        squawk={track.squawk}
                        emergencySquawk={track.emergencySquawk}
                      />
                    </div>
                  </td>
                  <td>
                    <IdentityBadge track={track} />
                  </td>
                  <td>
                    <span>{track.aircraftClass}</span>
                    <span className="ht-sub-meta"> ({track.classificationConfidence})</span>
                  </td>
                  <td className="ht-num">{formatAltitudeFeet(track.pressureAltitudeFeet)}</td>
                  <td className="ht-num">{formatSpeedKnots(track.groundSpeedKnots)}</td>
                  <td>
                    <ProvenanceBadge provenance={track.provenance} sourceId={track.sourceId} />
                  </td>
                  <td>
                    <FreshnessBadge track={track} />
                  </td>
                </tr>
              );
            })
          )}
        </tbody>
      </table>
    </div>
  );
}
