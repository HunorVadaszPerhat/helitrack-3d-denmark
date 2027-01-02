-- HeliTrack 3D Denmark - V14 Audit trail (Sub-Task 3.6.4)
-- Who looked at restricted data, changed it or took it out (HT-SEC-02). Each row has the hash of the
-- row before, so that a change can be detected (HT-SEC-03).

-- Only the bootstrap can create roles. It has to run once more on a database from before.
DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '${audit_role}') THEN
    CREATE ROLE "${audit_role}" WITH LOGIN;
  END IF;
EXCEPTION WHEN insufficient_privilege THEN
  RAISE EXCEPTION 'The database role ${audit_role} is missing'
    USING HINT = 'See "After pulling this version" in docs/runbooks/audit.md';
END;
$$;

CREATE TABLE audit_record (
  sequence       BIGINT PRIMARY KEY CHECK (sequence >= 1),
  at             TIMESTAMPTZ NOT NULL,
  user_name      TEXT NOT NULL,
  role           TEXT NOT NULL,
  action         TEXT NOT NULL CHECK (action IN ('VIEW', 'EXPORT', 'CHANGE', 'RESULT')),
  target         TEXT NOT NULL,
  detail         TEXT NOT NULL,
  previous_hash  TEXT NOT NULL,
  hash           TEXT NOT NULL
);

CREATE INDEX idx_audit_record_user ON audit_record (user_name, sequence);

-- As in V8: stops mistakes. Who is allowed to remove it is found out by the hashes.
CREATE TRIGGER audit_record_append_only
  BEFORE UPDATE OR DELETE OR TRUNCATE ON audit_record
  FOR EACH STATEMENT EXECUTE FUNCTION reject_edit();

-- One role only writes, the other one only reads. The bootstrap gives the second one all rights for
-- new tables, so they are taken away again. It does not exist in tests.
GRANT USAGE ON SCHEMA "${flyway:defaultSchema}" TO "${audit_role}";
GRANT INSERT ON audit_record TO "${audit_role}";
DO $$
BEGIN
  IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '${app_role}') THEN
    REVOKE ALL ON audit_record FROM "${app_role}";
    GRANT SELECT ON audit_record TO "${app_role}";
  END IF;
END;
$$;
