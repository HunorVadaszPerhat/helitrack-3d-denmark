# Local Infrastructure Start-Up Runbook

This runbook takes a machine that has never seen **HeliTrack 3D Denmark** from a clean clone to a verified, healthy local infrastructure stack (PostgreSQL 17 + PostGIS 3.7, Apache Kafka 4.4.0 in KRaft mode, and Keycloak 26.8.4 for sign-in) in under 15 minutes.

> **Training project — not for navigation.** Until Feature 3.6 (identity, access control and audit) is complete, all published ports bind strictly to `127.0.0.1` (localhost only).

---

## 1. Prerequisites

Confirm the following tools are installed and available on `PATH`:

| Tool | Minimum Version | Check Command |
| --- | --- | --- |
| Git | 2.30+ | `git --version` |
| Docker Engine / Desktop | 24+ (running daemon) | `docker info --format '{{.ServerVersion}}'` |
| Docker Compose | 5.x (`v5.8+` baseline) | `docker compose version` |
| OpenSSL | 3.x (or 1.1.1+) | `openssl version` |
| Python | 3.10+ (for offline pre-commit secret scan) | `python3 --version` |

> **Apple Silicon / ARM64 note:** `postgis/postgis:17-3.7` is currently published for `linux/amd64` only. `compose.yaml` declares `platform: linux/amd64`, so ensure Rosetta/QEMU emulation is enabled in Docker Desktop or Colima.

---

## 2. Clone and Configure Local Guard Rails (~1 minute)

```bash
git clone https://github.com/HunorVadaszPerhat/helitrack-3d-denmark.git
cd helitrack-3d-denmark

# Activate the versioned pre-commit secret scanner (HT-PLT-02)
git config core.hooksPath .githooks

# Generate random local-only password files in infra/secrets/ (gitignored, mounted at /run/secrets/)
./infra/scripts/init-local-secrets.sh
```

> **Optional overrides:** Non-secret defaults load automatically from `infra/config/local.env`. Copy `.env.example` to `.env` only if you need to change ports or select another profile (`HELITRACK_PROFILE=pipeline|staging|closed-site`). Never put passwords or API keys in `.env`.

---

## 3. Start the Local Stack (~1–3 minutes including first image pull)

Start PostgreSQL 17/PostGIS 3.7, Apache Kafka 4.4.0 (KRaft), Keycloak, and the one-shot bootstrappers with one command (`HT-PLT-01`):

```bash
docker compose up --wait
```

Wait for the one-shot `kafka-init` container to finish its topic creation and keyed partition smoke test (exit code must be `0`):

```bash
docker wait helitrack-kafka-init
docker compose ps -a
```

Expected status:
- `helitrack-postgres` — `Up ... (healthy)` on `127.0.0.1:5432->5432/tcp`
- `helitrack-kafka` — `Up ... (healthy)` on `127.0.0.1:9092->9092/tcp`
- `helitrack-keycloak` — `Up ... (healthy)` on `127.0.0.1:8081->8080/tcp`
- `helitrack-kafka-init` and `helitrack-keycloak-init` — `Exited (0)`

Then create your user, see the [Sign-in Runbook](sign-in.md). Without one, nobody can open HeliTrack.

---

## 4. Verify Every Component (~1 minute)

### 4.1 Verify PostGIS 3.7 and Least-Privilege Role Authentication (SCRAM-SHA-256)

```bash
# Unauthenticated TCP connection MUST be rejected
docker compose exec -T postgres psql -w -h 127.0.0.1 -U helitrack_app -d helitrack -c "SELECT 1;" || echo "OK: rejected without password"

# Authenticated application role queries PostGIS 3.7
APP_PW="$(tr -d '\r\n' < infra/secrets/postgres_app_password.secret)"
docker compose exec -T -e PGPASSWORD="${APP_PW}" postgres \
  psql -w -h 127.0.0.1 -U helitrack_app -d helitrack \
  -c "SELECT current_user, current_database(), postgis_full_version();"
```

Expected output: `current_user = helitrack_app`, `current_database = helitrack`, and `POSTGIS="3.7.0 ..."`.

### 4.2 Verify Kafka 4.4.0 Topic and Keyed Partition Round-Trip

```bash
docker compose logs kafka-init
```

Expected final line:
```text
PASS: Record keyed by '4581A2' round-tripped through expected partition 5 of 'surveillance.raw'.
```

### 4.3 Verify Named Volumes Persist Data

```bash
docker volume ls --filter name=helitrack
```

Expected volumes: `helitrack-postgres-data` and `helitrack-kafka-data`.

---

## 5. Everyday Lifecycle Commands

| Action | Command |
| --- | --- |
| Stop containers (keep volumes and data) | `docker compose down` |
| Start again against existing volumes | `docker compose up --wait` |
| Re-run Kafka topic/key round-trip smoke test | `docker compose run --rm kafka-init` |
| Full factory reset (wipes Postgres & Kafka volumes, and all users) | `docker compose down -v && docker compose up --wait` |
| Validate a different environment profile | `HELITRACK_PROFILE=closed-site docker compose config --quiet` |
| View service logs | `docker compose logs -f postgres kafka keycloak` |

---

## 6. Troubleshooting

| Symptom | Likely Cause | Fix |
| --- | --- | --- |
| `open .../infra/secrets/keycloak_db_password.secret: no such file or directory` after pulling a newer version | This version needs more secret files. | Run `./infra/scripts/init-local-secrets.sh` again. It keeps the files that exist. |
| `open .../infra/secrets/postgres_app_password.secret: no such file or directory` | Local secret files were not generated yet. | Run `./infra/scripts/init-local-secrets.sh` and retry `docker compose up --wait`. |
| `Bind for 127.0.0.1:5432 failed: port is already allocated` | Another local PostgreSQL instance is using port 5432. | Stop the conflicting service or copy `.env.example` to `.env` and set `POSTGRES_PORT=5433`. |
| `postgres` fails to authenticate after regenerating secrets | Secret files changed after the Postgres volume was already initialized. | Run `docker compose down -v && docker compose up --wait` to re-initialize the local volume with the new secret files. |
| `postgis/postgis:17-3.7` fails to start on ARM64 | `amd64` emulation is disabled in Docker. | Enable Rosetta / QEMU emulation in Docker Desktop settings and retry. |
| `git commit` fails with `COMMIT BLOCKED (HT-PLT-02)` | A secret, `.env`, `*.secret`, or API key pattern was staged. | Remove the secret from tracked files, store it in `infra/secrets/*.secret` (gitignored), and unstage the offending lines. |
