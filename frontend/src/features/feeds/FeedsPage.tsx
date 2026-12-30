import { useEffect, useState } from 'react';
import { feedStatuses } from '../../api/generated/helitrack';
import type { FeedHealthSnapshot } from '../../api/generated/model';
import { formatUtcIso } from '../../shared/aviationFormat';

/**
 * Surveillance feed health feature route wired to {@code GET /api/v1/feeds/status} (Sub-Task
 * 1.5.3, HT-ING-02).
 */
export function FeedsPage() {
  const [feeds, setFeeds] = useState<FeedHealthSnapshot[] | null>(null);
  const [error, setError] = useState<string | null>(null);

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

    return () => {
      active = false;
    };
  }, []);

  return (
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
  );
}
