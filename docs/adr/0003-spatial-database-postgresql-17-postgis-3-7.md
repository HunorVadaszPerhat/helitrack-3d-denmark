# ADR-0003: PostgreSQL 17 with PostGIS 3.7 and Least-Privilege Role Separation

- **Status:** Accepted
- **Date:** 2026-12-29
- **Feature:** 1.1 (Engineering foundation and local infrastructure)
- **Linked Requirements:** `HT-PLT-01`, `HT-PLT-02`, `HT-PLT-03`

## Context

HeliTrack 3D Denmark requires relational integrity and 3D spatial geometry support in a single database engine:
- 3D position storage (`geometry(PointZ, 4326)`) and daily flight trails (`LineStringZ`) indexed with `GiST` and `BRIN`.
- Versioned Danish airspace volumes (`ST_Intersects`, `ST_DWithin` on geography) and offshore wind-farm obstacle clearance in projected coordinates (`EPSG:25832`).
- Append-only hash-chained audit logs (Feature 3.6) and Hibernate Spatial 7.4.18 / JTS 1.19.0 integration (Feature 1.2).

The original project brief specified PostgreSQL 17 with PostGIS 3.5. Baseline verification on 29 December 2026 confirmed that the upstream `postgis/postgis` community image stopped building `3.5` tags in October 2026, meaning `17-3.5` no longer receives rebuilt Debian base images or security updates.

## Decision

Standardize on **PostgreSQL 17** with **PostGIS 3.7** (`postgis/postgis:17-3.7`, Debian Trixie base with `GEOS 3.15.1` and `PROJ 9.9.0`), enforcing three-tier role separation from bootstrap:
- `postgres` — bootstrap superuser (installs `postgis` extension only; never used by the application).
- `helitrack_owner` — non-superuser owner of database and schema `helitrack` (used exclusively by Flyway migrations in Feature 1.2).
- `helitrack_app` — non-superuser DML-only runtime role (`SELECT`, `INSERT`, `UPDATE`, `DELETE` and sequence `USAGE`/`SELECT` via `ALTER DEFAULT PRIVILEGES`; cannot `CREATE`/`DROP` tables or create trusted/untrusted extensions).

Passwords are never committed (`HT-PLT-02`); they are mounted read-only under `/run/secrets/` and enforced over TCP via `SCRAM-SHA-256`.

## Rejected Options

1. **PostgreSQL 17 with PostGIS 3.5 (original brief):**
   - *Why rejected:* Upstream community image builds for PostGIS 3.5 ceased in October 2026. Running an unmaintained container base image conflicts with our standing security rule (*no release carries a known critical vulnerability*) and future image-scan quality gates (Sub-Task 1.7.2).
2. **PostgreSQL 19 with PostGIS 3.7:**
   - *Why rejected:* PostgreSQL 19 is a brand-new major release with less production mileage alongside Hibernate Spatial 7.4.18, Flyway 12.11, and CloudNativePG 1.31.0. PostgreSQL 17 is supported until November 2029 and satisfies every feature requirement through Gate `G3`.
3. **Single superuser role shared by migrations and runtime application:**
   - *Why rejected:* Violates least privilege and separation of duties. Any SQL injection or application bug could drop historical trails, alter audit tables, or load arbitrary extensions.
4. **Separate NoSQL / dedicated GIS server alongside a relational DB:**
   - *Why rejected:* Splits transactional consistency between aircraft metadata, airspace validity windows, and spatial queries, adding unnecessary operational complexity for an air-gapped site.

## Consequences

- **Positive:** Receives weekly rebuilt Debian Trixie security base images (`postgis/postgis:17-3.7`) and modern `PROJ 9.9.0` / `GEOS 3.15.1` libraries needed for Danish `DVR90` and `EPSG:25832` transforms.
- **Positive:** Least-privilege roles and `SCRAM-SHA-256` file-mounted secrets are established before the first domain table is ever written.
- **Trade-off:** `postgis/postgis:17-3.7` is currently published for `linux/amd64` only. `compose.yaml` pins `platform: linux/amd64`, so ARM developer laptops run the container under Docker emulation (Rosetta / QEMU) with a small local performance overhead.
- **Trade-off:** PostGIS 3.7 removed `address_standardizer` and `postgis_tiger_geocoder` (US-only geocoding extensions), which HeliTrack does not use.

## Traceability

- Implemented in Sub-Tasks `1.1.1` (PostGIS 3.7 container), `1.1.2` (`infra/postgres/init/20-bootstrap-helitrack.sh` role separation), and `1.1.4` (`SCRAM-SHA-256` and `/run/secrets/` mounts).
- Extended in Feature `1.2` (Flyway migrations + `PointZ` GiST index) and Feature `2.2` (daily range partitions — native partitioning vs. TimescaleDB will be recorded in a Phase 2 ADR).
