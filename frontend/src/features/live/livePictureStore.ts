export interface LiveTrackItem {
  trackKey: string;
  icao24: string;
  sourceId: string;
  provenance: string;
  callsign: string | null;
  latitude: number;
  longitude: number;
  pressureAltitudeFeet: number | null;
  geometricAltitudeFeet: number | null;
  groundSpeedKnots: number | null;
  trueTrackDegrees: number | null;
  timeOfApplicability: string;
  timeOfReceipt: string;
}

export interface LiveTrackSnapshot {
  region: string;
  sequence: number;
  generatedAt: string;
  tracks: readonly LiveTrackItem[];
}

export interface LiveTrackDelta {
  region: string;
  sequence: number;
  type: 'UPSERT' | 'REMOVE';
  trackKey: string;
  track: LiveTrackItem | null;
  emittedAt: string;
}

export interface LiveResumeResponse {
  region: string;
  mode: 'DELTAS' | 'SNAPSHOT';
  snapshot: LiveTrackSnapshot | null;
  deltas: readonly LiveTrackDelta[];
  currentSequence: number;
}

export type ConnectionStatus = 'connecting' | 'live' | 'reconnecting' | 'resyncing';

export const BASE_RECONNECT_DELAY_MS = 500;
export const MAX_RECONNECT_DELAY_MS = 15_000;
export const HEARTBEAT_TIMEOUT_MS = 10_000;

/**
 * Computes growing exponential back-off delay for reconnect attempt {@code attempt} (0-indexed),
 * capped at {@value MAX_RECONNECT_DELAY_MS} ms (Sub-Task 2.3.3).
 */
export function computeReconnectDelayMs(attempt: number, jitterFraction = 0): number {
  const safeAttempt = Math.max(0, Math.floor(attempt));
  const raw = Math.min(MAX_RECONNECT_DELAY_MS, BASE_RECONNECT_DELAY_MS * 2 ** safeAttempt);
  const clampedJitter = Math.max(-0.2, Math.min(0.2, jitterFraction));
  return Math.round(raw * (1 + clampedJitter));
}

/**
 * Client-side live air-picture state machine implementing snapshot-on-subscribe, strict sequential
 * delta replay, gap detection, and reconnect recovery without page reload (Sub-Task 2.3.3,
 * HT-LIV-03).
 */
export class LivePictureStore {
  private readonly tracksByKey = new Map<string, LiveTrackItem>();
  private readonly pendingDeltas = new Map<number, LiveTrackDelta>();
  private currentSeq = 0;
  private initialized = false;
  private status: ConnectionStatus = 'connecting';
  private reconnectAttempt = 0;
  private lastActivityMs = 0;
  private gapDetected = false;

  getConnectionStatus(): ConnectionStatus {
    return this.status;
  }

  getCurrentSequence(): number {
    return this.currentSeq;
  }

  getReconnectAttempt(): number {
    return this.reconnectAttempt;
  }

  isGapDetected(): boolean {
    return this.gapDetected;
  }

  getTracks(): LiveTrackItem[] {
    return Array.from(this.tracksByKey.values()).sort((a, b) =>
      a.trackKey.localeCompare(b.trackKey)
    );
  }

  getLastActivityMs(): number {
    return this.lastActivityMs;
  }

  /** Marks heartbeat or frame receipt from server. */
  recordHeartbeat(nowMs: number): void {
    this.lastActivityMs = nowMs;
  }

  /** Returns true when no server frame or heartbeat has arrived within {@code timeoutMs}. */
  isHeartbeatExpired(nowMs: number, timeoutMs = HEARTBEAT_TIMEOUT_MS): boolean {
    return this.lastActivityMs > 0 && nowMs - this.lastActivityMs >= timeoutMs;
  }

  /** Called when the WebSocket drops; returns the next exponential back-off delay in ms. */
  onDisconnect(): number {
    this.status = 'reconnecting';
    const delay = computeReconnectDelayMs(this.reconnectAttempt);
    this.reconnectAttempt += 1;
    return delay;
  }

  /** Applies an atomic region snapshot and drains any newer contiguous buffered deltas. */
  applySnapshot(snapshot: LiveTrackSnapshot, nowMs: number): void {
    this.tracksByKey.clear();
    for (const item of snapshot.tracks) {
      this.tracksByKey.set(item.trackKey, item);
    }
    this.currentSeq = snapshot.sequence;
    this.initialized = true;
    this.gapDetected = false;
    this.reconnectAttempt = 0;
    this.status = 'live';
    this.lastActivityMs = nowMs;
    this.drainContiguousPending();
  }

  /**
   * Applies an incoming numbered delta. Buffers out-of-order sequences and sets {@code gapDetected}
   * if a sequence number was skipped so the transport can trigger {@code resume(currentSeq)}.
   */
  applyDelta(delta: LiveTrackDelta, nowMs: number): void {
    this.lastActivityMs = nowMs;
    if (!this.initialized) {
      this.pendingDeltas.set(delta.sequence, delta);
      return;
    }
    if (delta.sequence <= this.currentSeq) {
      return;
    }
    if (delta.sequence === this.currentSeq + 1) {
      this.applySingleDelta(delta);
      this.drainContiguousPending();
      this.gapDetected = this.pendingDeltas.size > 0;
      return;
    }
    // Sequence gap detected -> buffer and request gap recovery without losing buffered frames.
    this.pendingDeltas.set(delta.sequence, delta);
    this.gapDetected = true;
    this.status = 'resyncing';
  }

  /** Applies the server's reconnect resume response (missing deltas or fresh snapshot fallback). */
  applyResume(response: LiveResumeResponse, nowMs: number): void {
    this.lastActivityMs = nowMs;
    if (response.mode === 'SNAPSHOT' && response.snapshot) {
      this.applySnapshot(response.snapshot, nowMs);
      return;
    }
    for (const delta of response.deltas) {
      if (delta.sequence === this.currentSeq + 1) {
        this.applySingleDelta(delta);
      } else if (delta.sequence > this.currentSeq + 1) {
        this.pendingDeltas.set(delta.sequence, delta);
      }
    }
    this.drainContiguousPending();
    this.gapDetected = this.pendingDeltas.size > 0;
    this.reconnectAttempt = 0;
    this.status = this.gapDetected ? 'resyncing' : 'live';
  }

  private drainContiguousPending(): void {
    for (const seq of this.pendingDeltas.keys()) {
      if (seq <= this.currentSeq) {
        this.pendingDeltas.delete(seq);
      }
    }
    while (this.pendingDeltas.has(this.currentSeq + 1)) {
      const next = this.pendingDeltas.get(this.currentSeq + 1)!;
      this.pendingDeltas.delete(this.currentSeq + 1);
      this.applySingleDelta(next);
    }
  }

  private applySingleDelta(delta: LiveTrackDelta): void {
    if (delta.type === 'UPSERT' && delta.track) {
      this.tracksByKey.set(delta.trackKey, delta.track);
    } else if (delta.type === 'REMOVE') {
      this.tracksByKey.delete(delta.trackKey);
    }
    this.currentSeq = delta.sequence;
  }
}
