# Architecture Decision Records (ADRs)

This directory holds the permanent Architecture Decision Records for **HeliTrack 3D Denmark**.

Every technology or structural decision that is costly to reverse receives a numbered ADR (`NNNN-short-title.md`) that explicitly documents the context, the chosen design, the **rejected options** and why they were not selected, and the operational consequences (`HT-PLT-03`).

Version upgrades to baseline components happen in one planned step per phase gate (`G1`, `G2`, `G3`), each recorded as a new ADR that supersedes the earlier one.

## Decision Log

| ID | Title | Status | Date | Feature | Linked Requirement |
| --- | --- | --- | --- | --- | --- |
| [ADR-0001](0001-monorepo-repository-shape.md) | Monorepo repository shape and modular monolith backend | Accepted | 2026-12-29 | 1.1 | `HT-PLT-01`, `HT-PLT-03` |
| [ADR-0002](0002-event-platform-apache-kafka-4-4.md) | Apache Kafka 4.4.0 (KRaft mode) as the event backbone | Accepted | 2026-12-29 | 1.1 | `HT-PLT-01`, `HT-PLT-03` |
| [ADR-0003](0003-spatial-database-postgresql-17-postgis-3-7.md) | PostgreSQL 17 with PostGIS 3.7 and least-privilege role separation | Accepted | 2026-12-29 | 1.1 | `HT-PLT-01`, `HT-PLT-02`, `HT-PLT-03` |
| [ADR-0004](0004-frontend-typescript-7-1.md) | TypeScript 7.1.2 with `oxlint` and `orval` for the operator frontend | Accepted | 2026-12-29 | 1.1 | `HT-PLT-03` |
| [ADR-0005](0005-kafka-topic-and-key-design.md) | Kafka topic, partitioning, keying, and retention design | Accepted | 2026-12-30 | 2.1 | `HT-EVT-01`, `HT-PLT-03` |
| [ADR-0006](0006-event-format-protobuf.md) | Versioned Protocol Buffers (`proto3`) as the Kafka event format | Accepted | 2026-12-30 | 2.1 | `HT-EVT-01`, `HT-PLT-03` |
| [ADR-0007](0007-position-storage-native-partitions.md) | Native PostgreSQL 17 daily range partitioning for position storage | Accepted | 2026-12-30 | 2.2 | `HT-TRL-01`, `HT-PLT-03` |
| [ADR-0008](0008-push-channel-stomp-over-websocket.md) | STOMP over WebSocket as the live situation-picture push channel | Accepted | 2026-12-30 | 2.3 | `HT-LIV-01`, `HT-LIV-02`, `HT-LIV-03`, `HT-PLT-03` |
| [ADR-0011](0011-track-fusion-imm.md) | Plot-level IMM track fusion with estimated radar bias | Accepted | 2027-01-01 | 3.3 | `HT-RAP-02`, `HT-SUR-03` |
| [ADR-0012](0012-track-identity-and-symbols.md) | Track identity by rule or by hand, recorded first; APP-6 symbols | Accepted | 2027-01-01 | 3.3 | `HT-HMI-02` |
| [ADR-0013](0013-interference-monitor.md) | Suspected jamming and spoofing per grid cell, when several aircraft agree | Accepted | 2027-01-01 | 3.3 | `HT-RAP-02` |
| [ADR-0014](0014-tactical-exchange.md) | Cursor on Target for TAK clients; nothing leaves without a release rule | Accepted | 2027-01-01 | 3.3 | `HT-RAP-03` |
| [ADR-0015](0015-elevation-grid.md) | 10 m elevation grid that keeps the highest ground, as files on disk | Accepted | 2027-01-01 | 3.4 | `HT-TWS-02` |
| [ADR-0016](0016-look-ahead-volume.md) | Look-ahead volume that covers every likely path, searched from coarse to fine | Accepted | 2027-01-01 | 3.4 | `HT-TWS-01` |
| [ADR-0017](0017-terrain-warnings.md) | Terrain warnings: rising ground far ahead, sink rate close by, limits by flight phase | Accepted | 2027-01-01 | 3.4 | `HT-TWS-01`, `HT-TWS-03` |
| [ADR-0018](0018-offshore-warnings.md) | Offshore warnings: published limits for sink rate and height, and an estimated airspeed | Accepted | 2027-01-01 | 3.4 | `HT-TWS-01` |
| [ADR-0019](0019-nuisance-tuning.md) | Nuisance tuning: no change of a limit without a new published rate | Accepted | 2027-01-01 | 3.4 | `HT-TWS-01` |
| [ADR-0020](0020-offshore-flight-record.md) | Offshore flight record: append-only versions, no departure without endurance and number on board | Accepted | 2027-01-02 | 3.5 | `HT-OFF-03` |
| [ADR-0021](0021-offshore-progress-monitoring.md) | Offshore progress monitoring: the next expected call follows from the record | Accepted | 2027-01-02 | 3.5 | `HT-OFF-01` |
| [ADR-0022](0022-offshore-alerting-phases.md) | Offshore alerting phases: calculated from the record, started without the database | Accepted | 2027-01-02 | 3.5 | `HT-OFF-02` |
| [ADR-0023](0023-search-area.md) | Search area: one growing circle, with every assumption visible | Accepted | 2027-01-02 | 3.5 | `HT-OFF-02` |
| [ADR-0024](0024-search-patterns.md) | Search patterns: textbook geometry, one answer for the screen and the file | Accepted | 2027-01-02 | 3.5 | `HT-OFF-02` |
| [ADR-0025](0025-log-and-handover.md) | Log and handover: the report is made from the log each time, never stored | Accepted | 2027-01-02 | 3.5 | `HT-OFF-03` |
| [ADR-0026](0026-single-sign-on.md) | Single sign-on: Keycloak, PKCE, 5-minute tokens, a second factor, and no answer without a token | Accepted | 2027-01-02 | 3.6 | `HT-SEC-01` |
| [ADR-0027](0027-role-model.md) | Role model: one role per user, one rule per endpoint, and a measured matrix | Accepted | 2027-01-02 | 3.6 | `HT-SEC-01` |
| [ADR-0028](0028-release-labels.md) | Release labels: every answer is calculated for its reader, so it does not tell that something is missing | Accepted | 2027-01-02 | 3.6 | `HT-SEC-01`, `HT-RAP-03` |
| [ADR-0029](0029-append-only-audit.md) | Append-only audit: a hash chain in the database, and signed checkpoints outside of it | Accepted | 2027-01-02 | 3.6 | `HT-SEC-02`, `HT-SEC-03` |
| [ADR-0030](0030-emergency-access.md) | Emergency access: one role higher for a short time, checked at each request | Accepted | 2027-01-02 | 3.6 | `HT-SEC-01`, `HT-SEC-02` |

## Standard Structure

Every ADR in this repository uses the same five sections:
1. **Context** — The aviation, operational, and engineering constraints driving the choice.
2. **Decision** — What we chose and its exact pinned version or boundary.
3. **Rejected Options** — Every realistic alternative weighed and the concrete reason it was rejected (`HT-PLT-03`).
4. **Consequences** — Positive effects, trade-offs, and mitigations we accept.
5. **Traceability** — Feature IDs, requirements (`HT-*`), and follow-up milestones.
