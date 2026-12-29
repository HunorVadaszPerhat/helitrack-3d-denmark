# ADR-0001: Monorepo Repository Shape and Modular Monolith Backend

- **Status:** Accepted
- **Date:** 2026-12-29
- **Feature:** 1.1 (Engineering foundation and local infrastructure)
- **Linked Requirements:** `HT-PLT-01`, `HT-PLT-03`

## Context

HeliTrack 3D Denmark spans five tightly coupled areas: a Java 25 / Spring Boot backend, a React / CesiumJS / Three.js operator interface, a deterministic Danish helicopter traffic simulator, Docker/Kubernetes infrastructure definitions, and assurance documentation (ADRs, runbooks, traceability matrices).

In aviation ground-system software assurance (modelled on DO-278A), every release must be rebuildable from a single versioned configuration index (`HT-ASR-03`), with OpenAPI/Protobuf contracts, infrastructure definitions, and verification evidence locked to one exact Git tag.

## Decision

Store all components in a **single monorepo** with five top-level directories:
- `backend/` — Core surveillance service (modular monolith kept strictly separated by ArchUnit rules in Feature 1.2; only two processes split out later: the replay engine in 3.1 so replay can never touch a live channel, and the surveillance gateway in 3.2 so untrusted binary/multicast input runs isolated).
- `frontend/` — Operator web UI, 3D globe, and attitude inspector.
- `simulator/` — Deterministic Danish helicopter traffic simulator.
- `infra/` — Database bootstrap, Kafka bootstrap, per-environment profiles, secret tooling, and Phase 3 Kubernetes/offline manifests.
- `docs/` — ADRs, operational runbooks, traceability records, and assurance templates.

## Rejected Options

1. **Multi-repository layout (one Git repo per service/component):**
   - *Why rejected:* Splits contract changes (OpenAPI specs, Protobuf schemas, Kafka topic configs, and Compose/Helm manifests) across multiple commits and repositories, making atomic pull-request verification, single-tag rebuildability (`HT-ASR-03`), and air-gapped evidence packaging (Feature 3.7 / 3.9) significantly harder for a small team.
2. **Microservices from Day 1 (separate deployable services for ingest, tracks, alerts, weather, and API):**
   - *Why rejected:* Adds network serialization hops, distributed debugging overhead, and extra container/CI maintenance without a measured scaling bottleneck. Splitting out only replay (3.1) and the fuzzed surveillance gateway (3.2) achieves strict safety/security isolation where it actually matters.
3. **Single flat root project mixing backend, frontend, and infra files:**
   - *Why rejected:* Blurs ownership boundaries, complicates language-specific CI caching (Java/Gradle vs. Node/Vite), and obscures which files belong to operational code versus infrastructure and assurance documentation.

## Consequences

- **Positive:** One `git clone` and one `git tag` capture code, contracts, simulator scenarios, infrastructure, and assurance docs atomically.
- **Positive:** Local development starts from the repository root with a single `compose.yaml`.
- **Trade-off:** CI workflows (Feature 1.7) must scope build/test steps cleanly per top-level directory so a documentation edit does not unnecessarily rebuild Docker images, while keeping full-stack checks fast enough to stay under the 10-minute PR verdict target.

## Traceability

- Implemented in Sub-Task `1.1.1` (top-level directories and root `compose.yaml`).
- Backend internal module boundaries enforced by ArchUnit in Sub-Task `1.2.5`.
- Re-evaluated only if a measured throughput or isolation requirement arises before Gate `G3`.
