# Local Secrets Directory

Docker Compose mounts files in this directory read-only at `/run/secrets/<name>` inside containers so passwords and tokens never appear in `docker inspect` environment variables or in Git history (`HT-PLT-02`).

Every `*.secret` file in this directory is gitignored and blocked by the pre-commit secret scanner.

## Generating Local Secrets

Run the idempotent generator before starting the stack on a clean clone:

```bash
./infra/scripts/init-local-secrets.sh
```

This creates three random local-only password files (never overwriting existing ones):
- `postgres_superuser_password.secret`
- `postgres_owner_password.secret`
- `postgres_app_password.secret`
