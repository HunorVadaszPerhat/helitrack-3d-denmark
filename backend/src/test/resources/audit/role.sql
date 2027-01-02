-- As infra/postgres/init/20-bootstrap-helitrack.sh does it. The password is for a container that lives
-- as long as the test. The tests use the owner for all but the audit trail.
CREATE ROLE helitrack_audit WITH LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT
  PASSWORD 'testcontainers-ephemeral-only';
CREATE ROLE helitrack_app WITH LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT
  PASSWORD 'testcontainers-ephemeral-only';
ALTER DEFAULT PRIVILEGES GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO helitrack_app;
ALTER DEFAULT PRIVILEGES GRANT USAGE ON SCHEMAS TO helitrack_app;
