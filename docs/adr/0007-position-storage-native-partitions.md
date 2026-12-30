# ADR-0007: Native PostgreSQL 17 Daily Range Partitioning for Position Storage

- **Status:** Accepted
- **Date:** 2026-12-30
- **Feature:** 2.2 — 3D flight trails in PostGIS (Sub-Task 2.2.1)
- **Linked Requirements:** `HT-TRL-01`, `HT-PLT-03`

## 1. Context

HeliTrack 3D Denmark stores validated helicopter surveillance reports in `position_report` (`geometry(PointZ, 4326)`). Under offshore helicopter flight-following guidance (EU SPA.HOFO), tracking data must be retained for **at least 48 hours** and typically **30 days** (`HT-TRL-01`). At high ingest rates (up to 5,000 positions/second during stress tests or dense multi-sensor feeds), deleting expired rows with `DELETE FROM position_report WHERE time_of_applicability < ...` causes massive WAL amplification, table bloat, and multi-minute autovacuum stalls.

We must choose between **PostgreSQL 17 native declarative `RANGE` partitioning** and the **TimescaleDB** extension.

## 2. Decision

We use **PostgreSQL 17 native declarative `RANGE` partitioning by UTC day** on `time_of_applicability`:

- **Partition granularity:** One child table per UTC day (`position_report_YYYY_MM_DD`), plus a safety `position_report_default` partition so unexpected historical/out-of-window rows never fail ingestion.
- **Indexes inherited by every partition:**
  - `BRIN` index on `time_of_applicability` (`idx_position_report_time_brin`) — tiny index footprint (kilobytes instead of gigabytes) ideal for append-mostly time-series data.
  - `GiST` spatial index on `position` (`idx_position_report_position_gist`) — fast 2D/3D bounding-box queries per partition.
  - B-tree index on `(icao24, source_id, time_of_applicability DESC)` (`idx_position_report_aircraft_source_time`) and natural-key `UNIQUE (icao24, source_id, time_of_applicability)`.
- **Retention & expiry:** `PositionPartitionManager` pre-creates upcoming daily partitions and drops expired daily partitions with `DROP TABLE` (an O(1) metadata operation taking well under 1 second, zero vacuum bloat). Both Java and SQL enforce the **48-hour minimum retention floor** (`HT-TRL-01`).

## 3. Rejected Options

| Option | Why Rejected |
| --- | --- |
| **TimescaleDB extension** | Adds a third-party C extension that is not bundled in the pinned `postgis/postgis:17-3.7` image or standard CloudNativePG PostGIS images, complicating air-gapped Kubernetes delivery (3.7) and introducing Timescale Community License constraints for commercial deployments. |
| **Unpartitioned table with scheduled `DELETE`** | Dropping 24 hours of data (~10–400M rows under stress) generates gigabytes of WAL and dead tuples, causing vacuum stalls and failing the `< 1 s` daily expiry contract. |

## 4. Consequences

### Positive
- **Zero extra extensions:** Works out of the box on standard `postgis/postgis:17-3.7` and CloudNativePG (3.7).
- **Sub-second expiry:** Dropping an entire day's partition is a single catalog lock + unlink (`< 1 s`), regardless of whether the day holds 10,000 or 100,000,000 rows.
- **Partition pruning:** Queries constrained by `time_of_applicability` automatically skip unrelated daily partitions and their GiST indexes.

### Trade-offs & Mitigations
- **PostgreSQL requires the partition key in all `PRIMARY KEY` and `UNIQUE` constraints:** Our natural key `(icao24, source_id, time_of_applicability)` already includes `time_of_applicability`; the surrogate primary key becomes `(id, time_of_applicability)`.
- **Partitions must be created before traffic arrives:** Mitigated by `PositionPartitionManager.ensureDailyPartitions(...)` creating 7 days of lookahead partitions plus `position_report_default` as a safety net.

## 5. Traceability

- **Feature 2.2 / Sub-Task 2.2.1:** `V3__partitioned_position_report.sql`, `PositionPartitionManager`, `PartitionedPositionStoreTest`.
- **Requirements:** `HT-TRL-01` (48-hour minimum retention + configurable expiry), `HT-PLT-03` (ADR with rejected options).
