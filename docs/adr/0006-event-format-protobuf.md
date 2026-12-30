# ADR-0006: Versioned Protocol Buffers (`proto3`) as the Kafka Event Format

- **Status:** Accepted
- **Date:** 2026-12-30
- **Feature:** 2.1 — Kafka event backbone (Sub-Task 2.1.2)
- **Linked Requirements:** `HT-EVT-01`, `HT-PLT-03`

## 1. Context

HeliTrack 3D Denmark streams aviation surveillance reports (`surveillance.raw`), fused track states (`track.state`), and alert transitions (`alert.event`) through Apache Kafka 4.4.0. Multiple independent consumers — PostGIS trail persistence (2.2), WebSocket live picture push (2.3), geofencing/obstacle/conflict engines (2.5–2.7), and offline historical replay (3.1) — evolve on different schedules and must be able to read both historical events (stored for 48 hours to 30 days) and newly produced events without lockstep deployments.

In Phase 3, the platform must also deploy into air-gapped defence and offshore sites (3.7) and sustain high-rate surveillance bursts (3.8) without unnecessary operational dependencies.

## 2. Decision

We use **Protocol Buffers (`proto3`)** with explicit package versioning (`helitrack.events.v1`) as the wire format for all Kafka event payloads:

- **Runtime & compiler toolchain:** `com.google.protobuf:protobuf-java:4.36.2` and `io.github.ascopes:protobuf-maven-plugin:5.1.13` (both version-managed by Spring Boot 4.2.1), downloading the pinned `protoc` binary via Maven so no global OS compiler installation is required.
- **Schema location:** `backend/src/main/proto/helitrack/events/v1/` (`common.proto`, `surveillance_raw.proto`, `track_state.proto`, `alert_event.proto`), generating Java classes under `dk.helitrack.adapter.out.messaging.proto.v1`.
- **Nullable aviation fields:** Modeled with explicit `proto3` `optional` presence (`optional double pressure_altitude_ft`, `optional string squawk`, `optional int32 nic`, etc.) so a missing ADS-B field is never confused with zero (`0 ft` sea-level altitude or `0 kt` hover).
- **Backward-compatibility gate in CI:** Every pull request and push runs `infra/scripts/check-proto-breaking.mjs` (backed by unit tests in `infra/scripts/test-proto-breaking.mjs`). Removing a field, renaming a field, changing a field tag or wire type, changing cardinality (`repeated` vs singular), or removing/renumbering an enum value fails the build.
- **Evolution policy:**
  - **Backward-compatible changes** (adding a new `optional` field with a new unused tag number, or appending a new enum value) stay in `helitrack.events.v1`.
  - **Breaking changes** require a new major package (`helitrack.events.v2`) and a controlled dual-read migration window.

## 3. Rejected Options

| Option | Why Rejected |
| --- | --- |
| **Apache Avro (with Schema Registry)** | Requires running and securing a stateful Schema Registry service alongside Kafka, adding operational complexity for air-gapped Kubernetes delivery (3.7). Without a registry, embedding the writer schema in every message adds overhead or fragile custom framing. |
| **JSON Schema** | 3–5× larger wire payloads and slower serialization/deserialization at 2,000+ msg/s throughput (3.8). Field names travel on the wire instead of numeric tags, making safe schema evolution and compact historical retention more fragile than Protobuf. |
| **Java Serialization / Custom Binary Framing** | Java-only, insecure to deserialize untrusted payloads, and brittle across class refactorings. |

## 4. Consequences

### Positive
- **Forward & backward wire compatibility:** Older consumers safely ignore unknown tag numbers added by newer producers ("last month's consumer still reads today's event"), and newer consumers handle missing optional fields from older records.
- **Zero extra runtime infrastructure:** No Schema Registry is required to run locally, in CI, or in air-gapped sites.
- **Strict presence semantics:** `proto3` `optional` distinguishes "altitude = 0 ft" from "altitude not reported by transponder".
- **Compact & deterministic:** Binary encoding reduces Kafka broker disk footprint for 48-hour raw retention and 30-day alert retention.

### Trade-offs & Mitigations
- **Not human-readable on raw `kafka-console-consumer`:** Mitigated by providing typed dead-letter inspection in 2.1.4 and structured JSON logging of decoded domain fields at adapter boundaries.
- **Generated classes inflate bytecode line counts:** Mitigated by excluding `dk/helitrack/adapter/out/messaging/proto/**` from JaCoCo line-coverage thresholds so coverage gates measure hand-written production code.

## 5. Traceability

- **Feature 2.1 / Sub-Task 2.1.2:** Versioned Protobuf event schemas and CI backward-compatibility check.
- **Requirements:** `HT-EVT-01` (ordered event contracts per aircraft), `HT-PLT-03` (ADR with rejected options).
- **Follow-up:** Sub-Task 2.1.3 wires these Protobuf events into the idempotent producer and batched consumer; Sub-Task 2.1.4 routes malformed Protobuf payloads to the dead-letter topic.
