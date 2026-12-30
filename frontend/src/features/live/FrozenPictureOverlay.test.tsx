import { act, render, screen } from '@testing-library/react';
import { useEffect, useState } from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { FrozenPictureOverlay } from './FrozenPictureOverlay';
import type { FeedConnectivityState } from './frozenPictureWatchdog';

function SimulatedBackendWatchdogHarness({ backendUp }: { backendUp: boolean }) {
  const [lastUpdateMs, setLastUpdateMs] = useState<number | null>(() => Date.now());
  const [nowMs, setNowMs] = useState<number>(() => Date.now());
  const [feedState, setFeedState] = useState<FeedConnectivityState>('HEALTHY');

  useEffect(() => {
    const pollTimer = window.setInterval(() => {
      if (backendUp) {
        setLastUpdateMs(Date.now());
        setFeedState('HEALTHY');
      } else {
        setFeedState('OFFLINE');
      }
    }, 2000);

    const tickTimer = window.setInterval(() => {
      setNowMs(Date.now());
    }, 1000);

    return () => {
      window.clearInterval(pollTimer);
      window.clearInterval(tickTimer);
    };
  }, [backendUp]);

  return (
    <FrozenPictureOverlay
      lastUpdateMs={lastUpdateMs}
      nowMs={nowMs}
      feedState={feedState}
    />
  );
}

describe('FrozenPictureOverlay (Sub-Task 2.3.5, HT-LIV-02)', () => {
  beforeEach(() => {
    vi.useFakeTimers();
    vi.setSystemTime(new Date('2026-12-30T16:45:00Z'));
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it('shows [LIVE] while backend updates arrive, raises full-screen DATA FROZEN within 10 s when backend stops, and clears on recovery', () => {
    const { rerender } = render(<SimulatedBackendWatchdogHarness backendUp={true} />);

    // Healthy operation for 6 s: always [LIVE], never frozen.
    act(() => {
      vi.advanceTimersByTime(6_000);
    });
    expect(screen.getByTestId('picture-age-status').textContent).toContain('[LIVE]');
    expect(screen.queryByTestId('data-frozen-overlay')).toBeNull();

    // Stop the backend: within 9 s (strictly <= 10 s per HT-LIV-02) DATA FROZEN notice must appear!
    rerender(<SimulatedBackendWatchdogHarness backendUp={false} />);
    act(() => {
      vi.advanceTimersByTime(9_000);
    });

    const overlay = screen.getByTestId('data-frozen-overlay');
    expect(overlay.getAttribute('role')).toBe('alert');
    expect(overlay.textContent).toContain('DATA FROZEN');
    expect(overlay.textContent).toContain('OFFLINE');
    expect(overlay.textContent).toContain('9 s');

    // Backend recovers: next poll clears DATA FROZEN automatically without page reload.
    rerender(<SimulatedBackendWatchdogHarness backendUp={true} />);
    act(() => {
      vi.advanceTimersByTime(2_000);
    });
    expect(screen.queryByTestId('data-frozen-overlay')).toBeNull();
    expect(screen.getByTestId('picture-age-status').textContent).toContain('[LIVE]');
  });
});
