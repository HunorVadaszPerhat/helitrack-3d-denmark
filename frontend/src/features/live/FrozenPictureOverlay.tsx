import { formatUtcIso } from '../../shared/aviationFormat';
import {
  evaluatePictureFreshness,
  type FeedConnectivityState,
} from './frozenPictureWatchdog';

interface FrozenPictureOverlayProps {
  lastUpdateMs: number | null;
  nowMs: number;
  feedState: FeedConnectivityState;
  startedAtMs?: number;
}

/**
 * Displays live picture age + feed status and raises an unmistakable full-screen {@code DATA
 * FROZEN} warning notice whenever the picture stops updating for >= 8 s (guaranteed within the
 * 10 s {@code HT-LIV-02} requirement).
 */
export function FrozenPictureOverlay({
  lastUpdateMs,
  nowMs,
  feedState,
  startedAtMs,
}: FrozenPictureOverlayProps) {
  const evaluation = evaluatePictureFreshness(lastUpdateMs, nowMs, feedState, startedAtMs);
  const lastUpdateIso = lastUpdateMs !== null ? formatUtcIso(new Date(lastUpdateMs).toISOString()) : '—';

  return (
    <>
      <span
        data-testid="picture-age-status"
        className={
          evaluation.status === 'LIVE' ? 'ht-status ht-status-fresh' : 'ht-status ht-status-stale'
        }
      >
        <strong>{evaluation.label}</strong> · Age: {evaluation.pictureAgeSeconds} s · Feed:{' '}
        {evaluation.feedState}
      </span>

      {evaluation.frozen && (
        <div
          role="alert"
          aria-live="assertive"
          data-testid="data-frozen-overlay"
          style={{
            position: 'fixed',
            inset: 0,
            zIndex: 9999,
            backgroundColor: 'rgba(127, 29, 29, 0.72)',
            border: '6px solid #ef4444',
            display: 'flex',
            flexDirection: 'column',
            alignItems: 'center',
            justifyContent: 'center',
            textAlign: 'center',
            color: '#ffffff',
            padding: '2rem',
            pointerEvents: 'none',
          }}
        >
          <div
            style={{
              backgroundColor: 'rgba(24, 24, 27, 0.92)',
              border: '2px solid #fca5a5',
              borderRadius: '0.5rem',
              padding: '1.5rem 2.5rem',
              maxWidth: '36rem',
            }}
          >
            <h2 style={{ margin: '0 0 0.5rem', fontSize: '2rem', letterSpacing: '0.08em' }}>
              [!] DATA FROZEN
            </h2>
            <p style={{ margin: '0 0 0.75rem', fontSize: '1.05rem' }}>{evaluation.reason}</p>
            <p style={{ margin: '0 0 0.5rem', fontSize: '0.95rem' }}>
              Picture age: <strong>{evaluation.pictureAgeSeconds} s</strong> · Feed status:{' '}
              <strong>{evaluation.feedState}</strong> · Last update: <code>{lastUpdateIso}</code>
            </p>
            <p style={{ margin: 0, fontSize: '0.85rem', opacity: 0.9 }}>
              Displayed aircraft positions are no longer live. Attempting automatic reconnect…
            </p>
          </div>
        </div>
      )}
    </>
  );
}
