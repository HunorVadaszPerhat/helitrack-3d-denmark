# HeliTrack 3D Denmark

Real-time 3D helicopter tracking, Danish airspace monitoring, and offshore flight telemetry platform — built step by step from local infrastructure to an offline, assurance-ready system.

> **Notice:** Training and portfolio project only. **Not for navigation, air traffic control, or real search-and-rescue operations.** All public demonstrations and repository datasets use simulated traffic and invented airspace geometry only.

## Quick Start

Follow the [Local Infrastructure Start-Up Runbook](docs/runbooks/local-startup.md) to boot the verified PostgreSQL 17 / PostGIS 3.7, Apache Kafka 4.4.0 (KRaft) and Keycloak stack from a clean clone in under 15 minutes:

```bash
git config core.hooksPath .githooks
./infra/scripts/init-local-secrets.sh
docker compose up --wait
docker wait helitrack-kafka-init
./infra/scripts/create-user.sh your-user-name operator
```

Nothing answers without [signing in](docs/runbooks/sign-in.md), and then only what the [role](docs/runbooks/roles.md) allows.

## Repository Structure

| Directory | Purpose |
| --- | --- |
| [backend/](backend/README.md) | Java 25 & Spring Boot 4.2.1 core surveillance service (modular monolith) |
| [frontend/](frontend/README.md) | React 19.3.1, TypeScript 7.1.2, CesiumJS 1.148.1 & Three.js r187 operator UI |
| [simulator/](simulator/README.md) | Deterministic Danish helicopter traffic simulator (`SIMULATED` provenance) |
| [infra/](infra/README.md) | Database/Kafka bootstrap scripts, environment profiles, local secret tooling, and deployment manifests |
| [docs/](docs/README.md) | [Architecture Decision Records](docs/adr/README.md) and [operational runbooks](docs/runbooks/local-startup.md) |

## Governance & Roadmap

- Master roadmap and requirements: [GEMINI.md](GEMINI.md)
- Decision log (`HT-PLT-03`): [docs/adr/README.md](docs/adr/README.md)
- Licence: [LICENSE](LICENSE)