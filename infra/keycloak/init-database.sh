#!/usr/bin/env bash
# Creates the database of Keycloak and its owner (Sub-Task 3.6.1). Runs with every start and not only
# with the first one, because many installations had a PostgreSQL volume before Keycloak came.
set -euo pipefail

export PGHOST=postgres PGUSER=postgres
PGPASSWORD="$(< /run/secrets/postgres_superuser_password)"
export PGPASSWORD

psql -v ON_ERROR_STOP=1 -v password="$(< /run/secrets/keycloak_db_password)" --dbname postgres <<'EOSQL'
SELECT 'CREATE ROLE keycloak WITH LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE'
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'keycloak')\gexec
ALTER ROLE keycloak WITH PASSWORD :'password';
SELECT 'CREATE DATABASE keycloak OWNER keycloak'
WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = 'keycloak')\gexec
REVOKE ALL ON DATABASE keycloak FROM PUBLIC;
EOSQL
echo "The database of Keycloak is ready."
