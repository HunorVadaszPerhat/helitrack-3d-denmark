# ADR-0009: Hybrid PostGIS and In-Memory Airspace Check Strategy

- **Status:** Accepted
- **Date:** 2026-12-30
- **Sub-Task:** 2.5.3 (Danish airspace geofencing)
- **Requirements:** `HT-AIR-01`, `HT-AIR-02`, `HT-AIR-03`

## Context

HeliTrack must evaluate helicopter tracks against 3D, AIRAC-versioned Danish airspace volumes:
1. Containment (`inside` / `on-the-edge`) and geodesic approach proximity (`approaching` within a metre-based buffer at Danish latitudes `54°–58° N`, where 1° longitude is only ~62 km).
2. Strict vertical evaluation in the exact published datum (`SFC`, `AGL`, `AMSL`, `FL`, `UNL`) per `HT-AIR-02`.
3. Historical queries against any past AIRAC cycle (`HT-AIR-03`) and sub-2-second real-time entry alerting (`HT-AIR-01`).

## Decision

Adopt a **hybrid strategy** behind [`AirspaceDetectionPort`](../../backend/src/main/java/dk/helitrack/application/airspace/AirspaceDetectionPort.java):
- **PostGIS (`ST_Intersects` + `ST_DWithin` on `geography`)** is the authoritative spatial evaluator for temporal AIRAC queries, golden-set verification, and historical replay. Casting to `geography` avoids high-latitude WGS-84 degree distortion for approach buffers.
- **Pure-Java domain evaluation** ([`VerticalLimitEvaluator`](../../backend/src/main/java/dk/helitrack/domain/airspace/VerticalLimitEvaluator.java) and the hysteresis state machine in Sub-Task 2.5.4) owns all vertical-datum rules and alert state transitions in memory so the exact same logic applies to live alerts and historical replay with zero database round-trips for state transitions.

## Consequences

- Zero drift between vertical-datum rules across live monitoring, golden-set tests, and Phase 3 replay.
- If live throughput in Phase 3 (Feature 3.8) ever requires eliminating per-track PostGIS spatial queries on the hot path, an in-memory JTS `PreparedGeometry` cache can implement `AirspaceDetectionPort` without touching domain or alert logic.
