#!/usr/bin/env bash
# Starts Keycloak with passwords from files (Sub-Task 3.6.1, HT-PLT-02). Keycloak itself reads them
# only from variables. Set here, they are in this process only, and not in `docker inspect`.
set -euo pipefail

KC_DB_PASSWORD="$(< /run/secrets/keycloak_db_password)"
KC_BOOTSTRAP_ADMIN_PASSWORD="$(< /run/secrets/keycloak_admin_password)"
export KC_DB_PASSWORD KC_BOOTSTRAP_ADMIN_PASSWORD

exec /opt/keycloak/bin/kc.sh start --import-realm
