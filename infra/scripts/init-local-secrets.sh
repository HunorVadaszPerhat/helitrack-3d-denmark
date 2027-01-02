#!/usr/bin/env bash
# HeliTrack 3D Denmark - Local Secret File Initializer (Sub-Task 1.1.4)
# Generates random local-only password files for Docker Compose file-mounted secrets
# without ever storing credentials in Git (HT-PLT-02). Existing secret files are preserved.

set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
SECRETS_DIR="${HELITRACK_SECRETS_DIR:-${REPO_ROOT}/infra/secrets}"

SECRET_FILES=(
  "postgres_superuser_password.secret"
  "postgres_owner_password.secret"
  "postgres_app_password.secret"
  "postgres_audit_password.secret"
  "audit_signing_key.secret"
  "keycloak_db_password.secret"
  "keycloak_admin_password.secret"
)

# Restrict directory traversal on the host to the current user only.
mkdir -p "${SECRETS_DIR}"
chmod 700 "${SECRETS_DIR}"

for file in "${SECRET_FILES[@]}"; do
  target="${SECRETS_DIR}/${file}"
  if [[ -s "${target}" ]]; then
    echo "Keeping existing secret file: ${target}"
  else
    openssl rand -hex 24 > "${target}"
    # Container services run as non-root UIDs (e.g., postgres UID 999); the parent
    # directory is 0700 on the host while the bind-mounted file is read-only inside containers.
    chmod 644 "${target}"
    echo "Generated local secret file: ${target}"
  fi
done
