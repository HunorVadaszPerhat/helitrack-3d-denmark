import { useEffect, useState } from 'react';
import { useMay } from '../../auth/access';
import { fetchFromApi } from '../../auth/signIn';
import { feedStatuses } from '../../api/generated/helitrack';
import type { FeedHealthSnapshot } from '../../api/generated/model';
import { formatUtcIso } from '../../shared/aviationFormat';
import {
  PipelineHealthPanel,
  type PipelineMetricsSnapshot,
} from './PipelineHealthPanel';
import { TacticalExchangePanel } from '../tactical/TacticalExchangePanel';
import { useTacticalExchange } from '../tactical/useTacticalExchange';
import {
  RegionalWeatherPanel,
  type RegionalWeatherResponse,
} from '../weather/RegionalWeatherPanel';

/**
 * Surveillance feed health, Kafka pipeline lag / event age, and regional DMI weather dashboard
 * wired to {@code GET /api/v1/feeds/status}, {@code GET /api/v1/diagnostics/pipeline-metrics}, and
 * {@code GET /api/v1/weather/regions} (Sub-Tasks 1.5.3, 2.1.5, and 2.4.1).
 */
export function FeedsPage() {
  const seesPicture = useMay('SEE_PICTURE');
  const runsSystem = useMay('RUN_SYSTEM');
  return (
    <>
      <Feeds />
      {seesPicture && <TacticalExchange />}
      {seesPicture && <RegionalWeather />}
      {runsSystem && <PipelineHealth />}
    </>
  );
}

function Feeds() {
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

function TacticalExchange() {
  return <TacticalExchangePanel status={useTacticalExchange()} />;
}

function RegionalWeather() {
  const { data, error } = useAnswer<RegionalWeatherResponse>('/api/v1/weather/regions');
  return <RegionalWeatherPanel weather={data} error={error} />;
}

function PipelineHealth() {
  const { data, error } = useAnswer<PipelineMetricsSnapshot>(
    '/api/v1/diagnostics/pipeline-metrics'
  );
  return <PipelineHealthPanel metrics={data} error={error} />;
}

/** Asks once, when the page is opened. */
function useAnswer<T>(path: string): { data: T | null; error: string | null } {
  const [answer, setAnswer] = useState<{ data: T | null; error: string | null }>({
    data: null,
    error: null,
  });
  useEffect(() => {
    let active = true;
    fetchFromApi(path)
      .then(async (res) => {
        if (!res.ok) throw new Error(`${path} returned HTTP ${res.status}`);
        const data = (await res.json()) as T;
        if (active) setAnswer({ data, error: null });
      })
      .catch((err: unknown) => {
        if (active) setAnswer({ data: null, error: err instanceof Error ? err.message : path });
      });
    return () => {
      active = false;
    };
  }, [path]);
  return answer;
}
