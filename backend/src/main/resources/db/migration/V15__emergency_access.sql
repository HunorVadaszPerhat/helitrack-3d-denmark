-- HeliTrack 3D Denmark - V15 Emergency access (Sub-Task 3.6.5)
-- Who has worked in a higher role for a short time, and what somebody else thought about it. Three
-- append-only tables, because each step happens once.

CREATE TABLE emergency_access (
  number      BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  user_name   VARCHAR(64) NOT NULL CHECK (btrim(user_name) <> ''),
  role        VARCHAR(16) NOT NULL,
  working_as  VARCHAR(16) NOT NULL,
  reason      VARCHAR(500) NOT NULL CHECK (btrim(reason) <> ''),
  started_at  TIMESTAMPTZ NOT NULL,
  ends_at     TIMESTAMPTZ NOT NULL,

  CONSTRAINT chk_emergency_access_role CHECK (role <> working_as),
  CONSTRAINT chk_emergency_access_time
    CHECK (ends_at > started_at AND ends_at <= started_at + INTERVAL '60 minutes')
);

-- Only if the user has ended it before its time.
CREATE TABLE emergency_access_end (
  number    BIGINT PRIMARY KEY REFERENCES emergency_access (number),
  ended_at  TIMESTAMPTZ NOT NULL
);

CREATE TABLE emergency_access_review (
  number          BIGINT PRIMARY KEY REFERENCES emergency_access (number),
  reviewed_at     TIMESTAMPTZ NOT NULL,
  reviewed_by     VARCHAR(64) NOT NULL CHECK (btrim(reviewed_by) <> ''),
  justified       BOOLEAN NOT NULL,
  review_comment  VARCHAR(500) NOT NULL CHECK (btrim(review_comment) <> '')
);

CREATE TRIGGER emergency_access_append_only
  BEFORE UPDATE OR DELETE OR TRUNCATE ON emergency_access
  FOR EACH STATEMENT EXECUTE FUNCTION reject_edit();
CREATE TRIGGER emergency_access_end_append_only
  BEFORE UPDATE OR DELETE OR TRUNCATE ON emergency_access_end
  FOR EACH STATEMENT EXECUTE FUNCTION reject_edit();
CREATE TRIGGER emergency_access_review_append_only
  BEFORE UPDATE OR DELETE OR TRUNCATE ON emergency_access_review
  FOR EACH STATEMENT EXECUTE FUNCTION reject_edit();
