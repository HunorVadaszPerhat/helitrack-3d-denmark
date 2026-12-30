import { useEffect, useState } from 'react';
import { feedStatuses } from '../../api/generated/helitrack';
import type { FeedHealthSnapshot } from '../../api/generated/model';
import { formatUtcIso } from '../../shared/aviationFormat';
import {
  PipelineHealthPanel,
  type PipelineMetricsSnapshot,
} from './PipelineHealthPanel';

/**
 * Surveillance feed health and Kafka pipeline lag / event age dashboard wired to
 * {@code GET /api/v1/feeds/status} and {@code GET /api/v1/diagnostics/pipeline-metrics}
 * (Sub-Tasks 1.5.3 and 2.1.5).
 */
export function FeedsPage() {
  const [feeds, setFeeds] = useState<FeedHealthSnapshot[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [pipelineMetrics, setPipelineMetrics] = useState<PipelineMetricsSnapshot | null>(null);
  const [pipelineError, setPipelineError] = useState<string | null>(null);

  useEffect(() => {
    let active = true;
    feedStatuses()
      .then((response) => {
        if (!active) return;
        setFeeds(response.data);
        setError(null);
      })
      .catch((err: unknown) => {
        if (!active) return;
        setError(err instanceof Error ? err.message : 'Unable to reach feed status API');
      });

    fetch('/api/v1/diagnostics/pipeline-metrics')
      .then(async (res) => {
        if (!res.ok) {
          throw new Error(`Pipeline metrics API returned HTTP ${res.status}`);
        }
        return (await res.json()) as PipelineMetricsSnapshot;
      })
      .then((data) => {
        if (!active) return;
        setPipelineMetrics(data);
        setPipelineError(null);
      })
      .catch((err: unknown) => {
        if (!active) return;
        setPipelineError(
          err instanceof Error ? err.message : 'Unable to reach pipeline metrics API'
        );
      });

    return () => {
      active = false;
    };
  }, []);

  return (
    <>
      <section className="ht-panel">
        <h1>Surveillance Feed Status</h1>
        {error && (
          <p role="alert" className="ht-error-detail">
            [ERROR] {error}
          </p>
        )}
        {!error && !feeds && <p className="ht-muted">Checking surveillance feeds…</p>}
        {feeds && (
          <ul>
            {feeds.map((feed) => (
              <li key={feed.feedId}>
                <strong>{feed.feedId}</strong> — [{feed.state}] · Successes: {feed.totalSuccesses} ·
                Failures: {feed.totalFailures} · Evaluated:{' '}
                <code>{formatUtcIso(feed.evaluatedAt)}</code>
              </li>
            ))}
          </ul>
        )}
      </section>

      <PipelineHealthPanel metrics={pipelineMetrics} error={pipelineError} />
    </>
  );
}
