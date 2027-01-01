import { useEffect, useMemo, useState } from 'react';
import type {
  DataProvenance,
  TrackFreshness,
  TrackView,
} from '../../api/generated/model';
import { formatUtcIso } from '../../shared/aviationFormat';
import { TrackDetailPanel } from './TrackDetailPanel';
import { TrafficTable } from './TrafficTable';
import {
  sortTracks,
  trackKey,
  type SortDirection,
  type TrafficSortColumn,
} from './trackSorting';
import { useTracks } from './useTracks';

/**
 * Operator traffic view combining provenance/freshness filters, sortable traffic table, and
 * single-aircraft detail panel (Sub-Task 1.5.4, HT-HMI-01, HT-HMI-02).
 */
export function TrafficPage() {
  const [provenanceFilter, setProvenanceFilter] = useState<DataProvenance | ''>('');
  const [freshnessFilter, setFreshnessFilter] = useState<TrackFreshness | ''>('');
  const [sortColumn, setSortColumn] = useState<TrafficSortColumn>('callsign');
  const [sortDirection, setSortDirection] = useState<SortDirection>('asc');
  const [selectedKey, setSelectedKey] = useState<string | null>(null);

  const { data, error, loading, reload } = useTracks({
    provenance: provenanceFilter || undefined,
    freshness: freshnessFilter || undefined,
  });

  const sortedTracks = useMemo(
    () => (data ? sortTracks(data.tracks, sortColumn, sortDirection) : []),
    [data, sortColumn, sortDirection]
  );

  // The first aircraft is selected once. After that only the operator changes the selection: the
  // list moves all the time, and a half-written reason must not end up with another aircraft.
  useEffect(() => {
    if (!selectedKey && sortedTracks[0]) setSelectedKey(trackKey(sortedTracks[0]));
  }, [selectedKey, sortedTracks]);

  const selectedTrack: TrackView | null =
    sortedTracks.find((track) => trackKey(track) === selectedKey) ?? null;

  const handleSort = (column: TrafficSortColumn) => {
    if (column === sortColumn) {
      setSortDirection((prev) => (prev === 'asc' ? 'desc' : 'asc'));
    } else {
      setSortColumn(column);
      setSortDirection('asc');
    }
  };

  return (
    <section className="ht-panel">
      <div className="ht-toolbar">
        <div>
          <h1>Danish Airspace Traffic</h1>
          <p className="ht-muted">
            {data ? (
              <>
                Showing <strong>{data.totalCount}</strong> tracks · Evaluated{' '}
                <code>{formatUtcIso(data.evaluatedAt)}</code>
              </>
            ) : (
              'Loading active tracks…'
            )}
          </p>
        </div>

        <div className="ht-filters">
          <label className="ht-filter-field">
            <span>Source</span>
            <select
              value={provenanceFilter}
              onChange={(e) => setProvenanceFilter(e.target.value as DataProvenance | '')}
            >
              <option value="">All sources</option>
              <option value="SIMULATED">SIMULATED</option>
              <option value="LIVE">LIVE</option>
              <option value="REPLAY">REPLAY</option>
            </select>
          </label>

          <label className="ht-filter-field">
            <span>Freshness</span>
            <select
              value={freshnessFilter}
              onChange={(e) => setFreshnessFilter(e.target.value as TrackFreshness | '')}
            >
              <option value="">All tracks</option>
              <option value="FRESH">FRESH (≤ 60 s)</option>
              <option value="STALE">STALE (&gt; 60 s)</option>
            </select>
          </label>

          <button
            type="button"
            className="ht-button"
            onClick={reload}
            disabled={loading}
          >
            {loading ? 'Refreshing…' : 'Refresh'}
          </button>
        </div>
      </div>

      {error && (
        <p role="alert" className="ht-error-panel ht-error-detail">
          <span aria-hidden="true">[!] </span>
          {error}
        </p>
      )}

      <div className="ht-traffic-layout">
        <TrafficTable
          tracks={sortedTracks}
          sortColumn={sortColumn}
          sortDirection={sortDirection}
          selectedKey={selectedTrack ? trackKey(selectedTrack) : null}
          onSort={handleSort}
          onSelect={(track) => setSelectedKey(trackKey(track))}
        />
        <TrackDetailPanel track={selectedTrack} onIdentityChanged={reload} />
      </div>
    </section>
  );
}
