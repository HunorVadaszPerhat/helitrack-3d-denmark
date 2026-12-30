import { formatUtcIso } from '../../shared/aviationFormat';

export interface HopLatencySnapshot {
  hop: string;
  sampleCount: number;
  p50Ms: number;
  p95Ms: number;
  p99Ms: number;
  maxMs: number;
  exceedsWarningThreshold: boolean;
}

export interface PartitionLagSnapshot {
  topic: string;
  partition: number;
  lagRecords: number;
}

export interface PipelineMetricsSnapshot {
  warningThresholdMs: number;
  warningActive: boolean;
  warningReason: string | null;
  totalConsumerLag: number;
  partitionLag: PartitionLagSnapshot[];
  hops: HopLatencySnapshot[];
  evaluatedAt: string;
}

export const EVENT_AGE_P95_WARNING_MS = 2000;

interface PipelineHealthPanelProps {
  metrics: PipelineMetricsSnapshot | null;
  error: string | null;
}

function formatMs(ms: number): string {
  return `${Math.round(ms).toLocaleString('en-US')} ms`;
}

/**
 * Operator dashboard panel displaying Kafka consumer lag and per-hop event age percentiles
 * (Sub-Task 2.1.5). Raises an explicit icon + text warning banner whenever any hop's event age
 * p95 passes 2 s (2,000 ms).
 */
export function PipelineHealthPanel({ metrics, error }: PipelineHealthPanelProps) {
  if (error) {
    return (
      <section className="ht-panel" aria-label="Event Pipeline Lag and Age">
        <h2>Event Pipeline Lag &amp; Event Age</h2>
        <p role="alert" className="ht-error-detail">
          [ERROR] {error}
        </p>
      </section>
    );
  }

  if (!metrics) {
    return (
      <section className="ht-panel" aria-label="Event Pipeline Lag and Age">
        <h2>Event Pipeline Lag &amp; Event Age</h2>
        <p className="ht-muted">Loading Kafka lag and hop latency metrics…</p>
      </section>
    );
  }

  const breachingHop = metrics.hops.find(
    (h) => h.exceedsWarningThreshold || h.p95Ms > (metrics.warningThresholdMs || EVENT_AGE_P95_WARNING_MS)
  );
  const warningActive = metrics.warningActive || Boolean(breachingHop);
  const warningText =
    metrics.warningReason ??
    (breachingHop
      ? `Event age p95 (${Math.round(breachingHop.p95Ms)} ms) on hop '${breachingHop.hop}' exceeds ${Math.round(metrics.warningThresholdMs)} ms warning threshold`
      : null);

  return (
    <section className="ht-panel" aria-label="Event Pipeline Lag and Age">
      <h2>Event Pipeline Lag &amp; Event Age</h2>

      {warningActive && warningText ? (
        <div role="alert" className="ht-error-detail" data-testid="event-age-warning">
          <strong>[WARNING]</strong> {warningText}
        </div>
      ) : (
        <p data-testid="event-age-ok">
          <strong>[OK]</strong> All pipeline hops within{' '}
          {Math.round(metrics.warningThresholdMs / 1000)} s event age p95 budget.
        </p>
      )}

      <p>
        Total consumer lag: <strong>{metrics.totalConsumerLag}</strong> record(s) · Evaluated:{' '}
        <code>{formatUtcIso(metrics.evaluatedAt)}</code>
      </p>

      <table>
        <thead>
          <tr>
            <th>Hop</th>
            <th>Samples</th>
            <th>p50</th>
            <th>p95</th>
            <th>p99</th>
            <th>Max</th>
            <th>Status</th>
          </tr>
        </thead>
        <tbody>
          {metrics.hops.map((hop) => {
            const breach =
              hop.exceedsWarningThreshold || hop.p95Ms > metrics.warningThresholdMs;
            return (
              <tr key={hop.hop}>
                <td>
                  <code>{hop.hop}</code>
                </td>
                <td>{hop.sampleCount}</td>
                <td>{formatMs(hop.p50Ms)}</td>
                <td>
                  <strong>{formatMs(hop.p95Ms)}</strong>
                </td>
                <td>{formatMs(hop.p99Ms)}</td>
                <td>{formatMs(hop.maxMs)}</td>
                <td>{breach ? '[WARNING] > 2 s' : '[OK]'}</td>
              </tr>
            );
          })}
        </tbody>
      </table>

      {metrics.partitionLag.length > 0 && (
        <ul>
          {metrics.partitionLag.map((entry) => (
            <li key={`${entry.topic}-${entry.partition}`}>
              <code>
                {entry.topic}[{entry.partition}]
              </code>{' '}
              — lag: {entry.lagRecords} record(s)
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
