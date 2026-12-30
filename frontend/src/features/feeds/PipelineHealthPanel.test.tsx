import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import {
  PipelineHealthPanel,
  type HopLatencySnapshot,
  type PipelineMetricsSnapshot,
} from './PipelineHealthPanel';

const INGEST_HOP: HopLatencySnapshot = {
  hop: 'ingest',
  sampleCount: 40,
  p50Ms: 180,
  p95Ms: 320,
  p99Ms: 410,
  maxMs: 450,
  exceedsWarningThreshold: false,
};

const HEALTHY_METRICS: PipelineMetricsSnapshot = {
  warningThresholdMs: 2000,
  warningActive: false,
  warningReason: null,
  totalConsumerLag: 3,
  partitionLag: [
    { topic: 'surveillance.raw', partition: 0, lagRecords: 1 },
    { topic: 'surveillance.raw', partition: 2, lagRecords: 2 },
  ],
  hops: [
    INGEST_HOP,
    {
      hop: 'kafka_consume',
      sampleCount: 40,
      p50Ms: 290,
      p95Ms: 490,
      p99Ms: 620,
      maxMs: 700,
      exceedsWarningThreshold: false,
    },
  ],
  evaluatedAt: '2026-12-30T12:00:00Z',
};

describe('PipelineHealthPanel (Sub-Task 2.1.5)', () => {
  it('shows [OK] status and consumer lag when all hops are within 2 s p95 budget', () => {
    render(<PipelineHealthPanel metrics={HEALTHY_METRICS} error={null} />);

    expect(screen.getByTestId('event-age-ok').textContent).toContain('[OK]');
    expect(screen.queryByTestId('event-age-warning')).toBeNull();
    expect(screen.getByText(/Total consumer lag:/i).textContent).toContain('3');
    expect(screen.getByText('surveillance.raw[0]')).toBeTruthy();
  });

  it('raises a visible [WARNING] alert when event age p95 passes 2 s (2,000 ms)', () => {
    const degraded: PipelineMetricsSnapshot = {
      ...HEALTHY_METRICS,
      warningActive: true,
      warningReason:
        "Event age p95 (2450 ms) on hop 'kafka_consume' exceeds 2000 ms warning threshold",
      totalConsumerLag: 42,
      hops: [
        INGEST_HOP,
        {
          hop: 'kafka_consume',
          sampleCount: 40,
          p50Ms: 620,
          p95Ms: 2450,
          p99Ms: 2800,
          maxMs: 3100,
          exceedsWarningThreshold: true,
        },
      ],
    };

    render(<PipelineHealthPanel metrics={degraded} error={null} />);

    const alert = screen.getByRole('alert');
    expect(alert.getAttribute('data-testid')).toBe('event-age-warning');
    expect(alert.textContent).toContain('[WARNING]');
    expect(alert.textContent).toContain('2450 ms');
    expect(alert.textContent).toContain('kafka_consume');
    expect(screen.getByText('[WARNING] > 2 s')).toBeTruthy();
  });
});
