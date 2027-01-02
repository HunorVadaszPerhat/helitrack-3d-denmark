#!/usr/bin/env bash
# HeliTrack 3D Denmark - Database Bootstrap Script (Sub-Task 1.1.2)
# Runs during PostgreSQL container initialization after 10_postgis.sh.
# Creates the application database, separate owner (migration), application (runtime) and audit
# (insert-only, Sub-Task 3.6.4) roles with least-privilege grants, and enables the PostGIS extension.

set -euo pipefail

APP_DB="${HELITRACK_DB:-helitrack}"
APP_SCHEMA="${HELITRACK_SCHEMA:-helitrack}"
OWNER_ROLE="${HELITRACK_OWNER_ROLE:-helitrack_owner}"
APP_ROLE="${HELITRACK_APP_ROLE:-helitrack_app}"
AUDIT_ROLE="${HELITRACK_AUDIT_ROLE:-helitrack_audit}"

# Support optional file-mounted passwords (wired in Sub-Task 1.1.4) so no credential
# is ever committed to version control (HT-PLT-02).
OWNER_PASSWORD=""
if [[ -n "${HELITRACK_OWNER_PASSWORD_FILE:-}" && -f "${HELITRACK_OWNER_PASSWORD_FILE}" ]]; then
  OWNER_PASSWORD="$(tr -d '\r\n' < "${HELITRACK_OWNER_PASSWORD_FILE}")"
fi

APP_PASSWORD=""
if [[ -n "${HELITRACK_APP_PASSWORD_FILE:-}" && -f "${HELITRACK_APP_PASSWORD_FILE}" ]]; then
  APP_PASSWORD="$(tr -d '\r\n' < "${HELITRACK_APP_PASSWORD_FILE}")"
fi

AUDIT_PASSWORD=""
if [[ -n "${HELITRACK_AUDIT_PASSWORD_FILE:-}" && -f "${HELITRACK_AUDIT_PASSWORD_FILE}" ]]; then
  AUDIT_PASSWORD="$(tr -d '\r\n' < "${HELITRACK_AUDIT_PASSWORD_FILE}")"
fi

echo "Bootstrapping HeliTrack database '${APP_DB}' with roles '${OWNER_ROLE}', '${APP_ROLE}' and '${AUDIT_ROLE}'..."

# Step 1: Create least-privilege roles and the HeliTrack database on the cluster.
psql -v ON_ERROR_STOP=1 --username "${POSTGRES_USER}" --dbname postgres \
  -v app_db="${APP_DB}" \
  -v owner_role="${OWNER_ROLE}" \
  -v app_role="${APP_ROLE}" \
  -v owner_password="${OWNER_PASSWORD}" \
  -v app_password="${APP_PASSWORD}" \
  -v audit_role="${AUDIT_ROLE}" \
  -v audit_password="${AUDIT_PASSWORD}" <<'EOSQL'
SELECT format(
  'CREATE ROLE %I WITH LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT',
  :'owner_role'
)
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = :'owner_role')\gexec

SELECT format(
  'CREATE ROLE %I WITH LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT',
  :'app_role'
)
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = :'app_role')\gexec

-- It gets one right, from the migration that creates the audit table: to add records.
SELECT format(
  'CREATE ROLE %I WITH LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT',
  :'audit_role'
)
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = :'audit_role')\gexec

SELECT format('ALTER ROLE %I WITH PASSWORD %L', :'owner_role', :'owner_password')
WHERE :'owner_password' <> ''\gexec

SELECT format('ALTER ROLE %I WITH PASSWORD %L', :'app_role', :'app_password')
WHERE :'app_password' <> ''\gexec

SELECT format('ALTER ROLE %I WITH PASSWORD %L', :'audit_role', :'audit_password')
WHERE :'audit_password' <> ''\gexec

SELECT format('CREATE DATABASE %I OWNER %I', :'app_db', :'owner_role')
WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = :'app_db')\gexec

SELECT format('REVOKE ALL ON DATABASE %I FROM PUBLIC', :'app_db')\gexec
SELECT format('GRANT CONNECT, TEMP ON DATABASE %I TO %I', :'app_db', :'owner_role')\gexec
SELECT format('GRANT CONNECT, TEMP ON DATABASE %I TO %I', :'app_db', :'app_role')\gexec
SELECT format('GRANT CONNECT ON DATABASE %I TO %I', :'app_db', :'audit_role')\gexec
EOSQL

# Step 2: Configure schema ownership, PostGIS extension, search_path, and default privileges
# inside the HeliTrack database.
psql -v ON_ERROR_STOP=1 --username "${POSTGRES_USER}" --dbname "${APP_DB}" \
  -v app_db="${APP_DB}" \
  -v app_schema="${APP_SCHEMA}" \
  -v owner_role="${OWNER_ROLE}" \
  -v app_role="${APP_ROLE}" <<'EOSQL'
-- Enable PostGIS as the bootstrap superuser in the public schema so spatial types
-- and ST_* functions are available without granting extension-creation rights to app roles.
CREATE EXTENSION IF NOT EXISTS postgis SCHEMA public;

-- Lock down the public schema: neither role creates domain tables in public,
-- while both retain USAGE to resolve PostGIS types, functions, and spatial_ref_sys.
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
GRANT USAGE ON SCHEMA public TO :"owner_role", :"app_role";

-- Create the dedicated application schema owned exclusively by the migration role.
CREATE SCHEMA IF NOT EXISTS :"app_schema" AUTHORIZATION :"owner_role";
REVOKE ALL ON SCHEMA :"app_schema" FROM PUBLIC;
GRANT USAGE ON SCHEMA :"app_schema" TO :"app_role";

-- Resolve application tables in the dedicated schema first, then PostGIS objects in public.
ALTER DATABASE :"app_db" SET search_path TO :"app_schema", public;

-- Grant read/write (DML only) on any existing tables/sequences in the application schema.
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA :"app_schema" TO :"app_role";
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA :"app_schema" TO :"app_role";

-- Ensure future tables and sequences created by Flyway (running as owner_role) are
-- automatically readable and writable by app_role, without granting DDL or DROP rights.
ALTER DEFAULT PRIVILEGES FOR ROLE :"owner_role" IN SCHEMA :"app_schema"
  GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO :"app_role";

ALTER DEFAULT PRIVILEGES FOR ROLE :"owner_role" IN SCHEMA :"app_schema"
  GRANT USAGE, SELECT ON SEQUENCES TO :"app_role";
EOSQL

echo "HeliTrack database bootstrap completed."
