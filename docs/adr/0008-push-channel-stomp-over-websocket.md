# ADR-0008: STOMP over WebSocket as the Live Situation-Picture Push Channel

- **Status:** Accepted
- **Date:** 2026-12-30
- **Feature:** 2.3 — Live picture over WebSocket (Sub-Task 2.3.1)
- **Linked Requirements:** `HT-LIV-01`, `HT-LIV-02`, `HT-LIV-03`, `HT-PLT-03`

## 1. Context

Polling `GET /api/v1/tracks` every 2 seconds introduces avoidable display latency and cannot immediately notify operators when the live surveillance picture stalls. HeliTrack needs a server-push channel that delivers 95% of position updates within 1 second across 500 tracks (`HT-LIV-01`), supports region-scoped subscriptions (`denmark`, `north-sea`, `zealand`, `jutland`), delivers an atomic snapshot on subscribe followed by numbered deltas, survives slow clients without blocking others, and allows the browser to report measured end-to-end display latency back to the backend.

We weighed three push protocols: **STOMP over WebSocket**, **plain WebSocket**, and **Server-Sent Events (SSE)**.

## 2. Decision

We use **STOMP over WebSocket** (`spring-boot-starter-websocket` on Spring Boot 4.2.1 / Spring Framework 7.1) over endpoint `/ws/airspace`:

- **Region destinations:**
  - Snapshot on subscribe: `@SubscribeMapping("/airspace.{region}/snapshot")` (returns `LiveTrackSnapshot` with exact monotonic `sequence`).
  - Numbered deltas: `/topic/airspace.{region}` (broadcasts `LiveTrackDelta` with strictly increasing `sequence`, `UPSERT` or `REMOVE`).
- **Convergence rule:** Clients subscribe to `/topic/airspace.{region}` first, buffer incoming deltas, receive `LiveTrackSnapshot(seq = S)`, and apply only buffered deltas with `delta.sequence > S`. Late joiners converge deterministically to the exact same picture as early subscribers.
- **Built-in heartbeats & framing:** STOMP natively carries heartbeats (used for frozen-picture detection in 2.3.3/2.3.5), destination routing, and bidirectional client-to-server frames (e.g., latency telemetry).

## 3. Rejected Options

| Option | Why Rejected |
| --- | --- |
| **Plain WebSocket** | Requires inventing and maintaining custom message framing, pub/sub destination routing, subscribe-time snapshot semantics, and heartbeat negotiation from scratch. |
| **Server-Sent Events (SSE)** | Unidirectional text stream (cannot send browser display-latency telemetry back on the same channel), lacks native multi-topic subscription multiplexing over one connection, and suffers from browser 6-connection-per-origin limits under HTTP/1.1. |

## 4. Consequences

### Positive
- First-class Spring Framework 7.1 support (`@SubscribeMapping`, `SimpMessagingTemplate`, heartbeats, and channel interceptors for RBAC in Feature 3.6).
- Clean separation between snapshot-on-subscribe and numbered incremental deltas.
- Full-duplex channel ready for browser latency feedback and future operator acknowledgements.

### Trade-offs & Mitigations
- **Text-framed STOMP headers add minor overhead compared to raw binary WebSocket:** Mitigated by coalescing updates per aircraft/client/second in 2.3.2 so bandwidth stays compact even at 500 tracks.
- **Browser clients need a STOMP client library or lightweight STOMP framer:** Standard `@stomp/stompjs` (or minimal typed STOMP helper) handles reconnection and heartbeats cleanly in 2.3.3.

## 5. Traceability

- **Feature 2.3 / Sub-Tasks 2.3.1–2.3.5:** `StompWebSocketConfiguration`, `LiveAirspacePicture`, `LiveAirspaceStompController`, `LivePictureStompConvergenceTest`.
- **Requirements:** `HT-LIV-01`, `HT-LIV-02`, `HT-LIV-03`, `HT-PLT-03`.
