# ADR-0002: Apache Kafka 4.4.0 (KRaft Mode) as the Event Backbone

- **Status:** Accepted
- **Date:** 2026-12-29
- **Feature:** 1.1 (Engineering foundation and local infrastructure)
- **Linked Requirements:** `HT-PLT-01`, `HT-PLT-03`

## Context

Surveillance systems are multi-consumer event pipelines: raw sensor plots (`surveillance.raw`), fused/filtered tracks (`track.state`), and alert state transitions (`alert.event`) must flow without any slow consumer stalling ingestion.

Three domain and delivery requirements govern the event platform:
1. **Per-aircraft ordering (`HT-EVT-01`):** Reports for the same 24-bit ICAO aircraft address must be processed in order.
2. **Time-bounded log retention & historical replay (`HT-TRL-01`, Feature 3.1):** Tracking data must be retained for at least 48 hours under EU `SPA.HOFO` guidance and replayed deterministically for post-incident investigation.
3. **Air-gapped Kubernetes deployment (Feature 3.7):** The chosen broker and exact version must be deployable via Strimzi 1.4.0 on an offline k3s cluster.

The original project brief proposed Apache Kafka 3.9 (with RabbitMQ as an alternative). Baseline verification on 29 December 2026 showed that Kafka 3.9 left Apache's supported release list in July 2026, and Strimzi 1.4.0 accepts Kafka 4.3 and 4.4 only.

## Decision

Standardize on **Apache Kafka 4.4.0** (`apache/kafka:4.4.0`, multi-arch `amd64`/`arm64`) running in **KRaft mode** (combined `broker,controller` locally in Docker Compose; Strimzi-managed cluster in Phase 3), paired with Spring Boot 4.2.1's matching Kafka client.

Disable automatic topic creation (`KAFKA_AUTO_CREATE_TOPICS_ENABLE=false`) and provision topics explicitly with deliberate partition counts and retention (`surveillance.raw`: 6 partitions locally, `retention.ms=172800000` / 48 hours minimum).

## Rejected Options

1. **Apache Kafka 3.9 (original brief):**
   - *Why rejected:* Reached end-of-life in July 2026 and is rejected by Strimzi 1.4.0 (which only supports Kafka 4.3 and 4.4). Choosing 3.9 would block air-gapped Kubernetes delivery in Feature 3.7 and carry unpatched CVEs.
2. **RabbitMQ / RabbitMQ Streams (alternative mentioned in the brief):**
   - *Why rejected:* Traditional RabbitMQ queues delete messages on acknowledgement and do not match Kafka's partitioned append-only log model needed for independent consumer groups (tracking, trail persistence, alerting, WebSocket push, and replay). Even with RabbitMQ Streams, the ecosystem lacks Strimzi's declarative Kubernetes operator alignment and standard key-hashed partition routing semantics used across aviation/telemetry pipelines.
3. **ZooKeeper-based Kafka deployment:**
   - *Why rejected:* ZooKeeper support was removed in Kafka 4.x. KRaft eliminates a separate coordination cluster, cuts local memory footprint, and simplifies offline cluster recovery.

## Consequences

- **Positive:** One broker image (`apache/kafka:4.4.0`) runs natively on both `amd64` and `arm64`, matches Spring Boot 4.2.1's client library, and deploys directly on Strimzi 1.4.0 in Feature 3.7.
- **Positive:** Murmur2 key partitioning on ICAO24 addresses preserves strict per-aircraft ordering while enabling horizontal consumer scaling.
- **Trade-off:** Disabling auto-topic creation requires explicit bootstrap scripts (`infra/kafka/bootstrap/init-topics.sh`) locally and declarative `KafkaTopic` resources in Kubernetes.
- **Trade-off:** Local single-broker deployments must explicitly set single-node replication factors (`1`) for internal state topics (`__consumer_offsets`, `__transaction_state`, `__share_group_state`), whereas the `closed-site` profile uses replication factor `3`.

## Traceability

- Implemented in Sub-Tasks `1.1.1` (KRaft broker container) and `1.1.3` (`surveillance.raw` bootstrap and Murmur2 round-trip smoke test).
- Extended in Feature `2.1` (Protobuf schemas, `track.state`, `alert.event`, dead-letter topic) and Feature `3.7` (Strimzi 1.4.0 air-gapped deployment).
