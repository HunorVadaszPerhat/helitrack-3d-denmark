# Local Secrets Directory

Docker Compose mounts files in this directory read-only at `/run/secrets/<name>` inside containers so passwords and tokens never appear in `docker inspect` environment variables or in Git history (`HT-PLT-02`).

Every `*.secret` file in this directory is gitignored and blocked by the pre-commit secret scanner.

## Generating Local Secrets

Run the idempotent generator before starting the stack on a clean clone:

```bash
./infra/scripts/init-local-secrets.sh
```

This creates random local-only files (never overwriting existing ones):
- `postgres_superuser_password.secret`
- `postgres_owner_password.secret`
- `postgres_app_password.secret`
- `postgres_audit_password.secret`
- `audit_signing_key.secret`: signs the checkpoints of the [audit trail](../../docs/runbooks/audit.md). With another key, the old checkpoints are no longer valid
- `keycloak_db_password.secret`
- `keycloak_admin_password.secret`

## Optional Live Surveillance Secret (Feature 1.3)

Live OpenSky Network polling is disabled by default (`HELITRACK_TRAFFIC_SOURCE=simulator`). When you enable live polling with your own OpenSky OAuth2 client:
- Set `OPENSKY_CLIENT_ID` in your local `.env` (non-secret).
- Save your OAuth2 client secret in `infra/secrets/opensky_client_secret.secret` (gitignored and loaded automatically via Spring Boot `configtree`). Never place it in `.env`, `application.yaml`, or Git.
