import { useEffect, useState } from 'react';
import { listTracks } from '../../api/generated/helitrack';
import type { TracksResponse } from '../../api/generated/model';

/**
 * Traffic feature route shell wired to the Orval-generated {@code GET /api/v1/tracks} client
 * (Sub-Task 1.5.3; full sortable table and aircraft detail panel are built in Sub-Task 1.5.4).
 */
export function TrafficPage() {
  const [data, setData] = useState<TracksResponse | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let active = true;
    listTracks()
      .then((response) => {
        if (!active) return;
        if (response.status === 200) {
          setData(response.data);
          setError(null);
        } else {
          setError(`[${response.data.errorCode}] ${response.data.detail}`);
        }
      })
      .catch((err: unknown) => {
        if (!active) return;
        setError(err instanceof Error ? err.message : 'Unable to reach traffic API');
      });

    return () => {
      active = false;
    };
  }, []);

  return (
    <section className="ht-panel">
      <h1>Danish Airspace Traffic</h1>
      {error && (
        <p role="alert" className="ht-error-detail">
          [ERROR] {error}
        </p>
      )}
      {!error && !data && <p className="ht-muted">Loading active tracks…</p>}
      {data && (
        <p className="ht-muted">
          Active tracks: <strong>{data.totalCount}</strong> · Evaluated at{' '}
          <code>{data.evaluatedAt}</code>
        </p>
      )}
    </section>
  );
}
