/**
 * Frozen-picture watchdog evaluating picture age and feed reachability (Sub-Task 2.3.5,
 * HT-LIV-02: "The interface shall warn the operator within 10 s when the picture stops updating").
 *
 * Uses an 8 s freeze threshold so even with 1 s UI polling/ticker granularity the full-screen
 * DATA FROZEN notice is guaranteed to appear strictly within 10 s of a backend stop.
 */

export const DEGRADED_THRESHOLD_MS = 4_000;
export const FROZEN_THRESHOLD_MS = 8_000;

export type PictureFreshnessStatus = 'LIVE' | 'DEGRADED' | 'FROZEN';
export type FeedConnectivityState = 'HEALTHY' | 'DEGRADED' | 'OFFLINE';

export interface PictureFreshnessEvaluation {
  status: PictureFreshnessStatus;
  frozen: boolean;
  pictureAgeMs: number;
  pictureAgeSeconds: number;
  feedState: FeedConnectivityState;
  label: string;
  reason: string | null;
}

export function evaluatePictureFreshness(
  lastUpdateMs: number | null,
  nowMs: number,
  feedState: FeedConnectivityState,
  startedAtMs = nowMs
): PictureFreshnessEvaluation {
  const referenceMs = lastUpdateMs ?? startedAtMs;
  const pictureAgeMs = Math.max(0, nowMs - referenceMs);
  const pictureAgeSeconds = Math.floor(pictureAgeMs / 1000);

  if (pictureAgeMs >= FROZEN_THRESHOLD_MS) {
    return {
      status: 'FROZEN',
      frozen: true,
      pictureAgeMs,
      pictureAgeSeconds,
      feedState,
      label: '[!] DATA FROZEN',
      reason:
        feedState === 'OFFLINE'
          ? `Backend unreachable — no surveillance update for ${pictureAgeSeconds} s`
          : `Picture stopped updating — last frame ${pictureAgeSeconds} s ago`,
    };
  }

  if (pictureAgeMs >= DEGRADED_THRESHOLD_MS || feedState !== 'HEALTHY') {
    return {
      status: 'DEGRADED',
      frozen: false,
      pictureAgeMs,
      pictureAgeSeconds,
      feedState,
      label: '[WARN] PICTURE LAGGING',
      reason: `No new update for ${pictureAgeSeconds} s (feed: ${feedState})`,
    };
  }

  return {
    status: 'LIVE',
    frozen: false,
    pictureAgeMs,
    pictureAgeSeconds,
    feedState,
    label: '[LIVE]',
    reason: null,
  };
}
