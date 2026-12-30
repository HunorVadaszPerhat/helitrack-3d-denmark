# ADR-0005: Kafka Topic, Partitioning, Keying, and Retention Design

- **Status:** Accepted
- **Date:** 2026-12-30
- **Sub-Task / Requirement:** 2.1.1, `HT-EVT-01`, `HT-PLT-03`
- **Supersedes / Relates to:** [ADR-0002](0002-event-platform-apache-kafka-4-4.md)

## Context

HeliTrack 3D Denmark ingests surveillance observations from multiple sources (OpenSky live feed,
traffic simulator, and later 1090ES/ASTERIX receivers) and fans them out to independent downstream
consumers: track estimation, 3D PostGIS trail storage, live WebSocket push, geofencing/obstacle
alerting, and historical replay.

Requirement `HT-EVT-01` mandates that **the system shall process the events of one aircraft in the
order in which they apply**, even when consumer instances scale up, scale down, or rebalance. EU
offshore helicopter tracking guidance (SPA.HOFO) also requires tracking data to remain available on
the ground for at least 48 hours.

## Decision

We standardize three co-partitioned Kafka 4.4.0 topics keyed by canonical uppercase 6-character
hexadecimal **ICAO 24-bit aircraft address** (`Icao24.hex()`, e.g., `458801`):

| Topic | Partitions | Partition Key | Retention (local / prod) | Cleanup Policy | Single Writer Module |
|---|---:|---|---|---|---|
| `surveillance.raw` | 6 | `ICAO24` (UTF-8 uppercase) | 48 h (`172,800,000 ms`) / 30 d | `delete` | Traffic adapters / gateway |
| `track.state` | 6 | `ICAO24` (UTF-8 uppercase) | 24 h (`86,400,000 ms`) / 7 d | `compact,delete` | Track module |
| `alert.event` | 6 | `ICAO24` (UTF-8 uppercase) | 30 d (`2,592,000,000 ms`) / 30 d | `delete` | Alert module |

### Ordering & Rebalance Guarantees

1. **Co-partitioning by `ICAO24`:** All three topics use 6 partitions with Kafka's default Murmur2
   partitioner on the UTF-8 `ICAO24` key, guaranteeing that every event for a given aircraft lands
   on the exact same partition number across all topics.
2. **Idempotent producers (`enable.idempotence=true`, `acks=all`, `max.in.flight.requests.per.connection <= 5`):**
   Prevents broker retries from reordering batches within a partition.
3. **Cooperative sticky rebalancing (`CooperativeStickyAssignor`) + synchronous commit on
   revocation:** Consumers commit their last processed offset synchronously inside
   `ConsumerRebalanceListener.onPartitionsRevoked(...)` before releasing a partition, so the
   receiving consumer resumes strictly at the next offset without reordering or losing per-aircraft
   sequence (`HT-EVT-01`).

## Rejected Options

1. **Keying by `sourceId` or random UUID:** Rejected because reports for the same aircraft from
   different polls or sensors would scatter across partitions and arrive out of order at track
   estimation consumers, violating `HT-EVT-01`.
2. **Single partition per topic (`partitions=1`):** Rejected because it caps horizontal consumer
   parallelism at 1 and cannot isolate slow consumers across Danish/North Sea traffic bursts.
3. **High partition count (`partitions=64+`):** Rejected because 500–2,000 active helicopters at
   1–10 Hz easily fit within 6 partitions; 64+ partitions add broker memory and rebalance latency
   without throughput benefit on a single-node local or small air-gapped cluster.
4. **Retention under 48 hours on `surveillance.raw`:** Rejected because offshore flight-following
   guidance requires at least 48 hours of retained tracking data and Phase 3 replay depends on it.

## Consequences

- Up to 6 consumer instances per consumer group can process `surveillance.raw`, `track.state`, and
  `alert.event` in parallel while preserving strict per-aircraft ordering.
- Adding a dead-letter topic (`surveillance.raw.dlt` in Sub-Task 2.1.4) will follow the same
  `ICAO24` key convention so poison messages remain correlated to their aircraft.
