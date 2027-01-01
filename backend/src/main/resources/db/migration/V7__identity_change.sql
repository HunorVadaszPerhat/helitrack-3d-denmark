-- HeliTrack 3D Denmark - V7 Identity changes (Sub-Task 3.3.3)
-- One row for every change of the identity of a track, by rule or by hand. Rows are only ever added.

CREATE TABLE identity_change (
  id                 BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  track_id           UUID NOT NULL,          -- unique for ever; track_number is reused after a restart
  track_number       INTEGER NOT NULL CHECK (track_number BETWEEN 1 AND 65535),
  provenance         VARCHAR(16) NOT NULL CHECK (provenance IN ('LIVE', 'SIMULATED', 'REPLAY')),
  icao24             VARCHAR(6) NOT NULL,
  previous_identity  VARCHAR(16) NOT NULL
    CHECK (previous_identity IN ('FRIEND', 'NEUTRAL', 'UNKNOWN', 'SUSPECT')),
  identity           VARCHAR(16) NOT NULL
    CHECK (identity IN ('FRIEND', 'NEUTRAL', 'UNKNOWN', 'SUSPECT')),
  set_by             VARCHAR(16) NOT NULL CHECK (set_by IN ('RULE', 'OPERATOR')),
  reason             VARCHAR(500) NOT NULL CHECK (btrim(reason) <> ''),
  operator_id        VARCHAR(64),
  changed_at         TIMESTAMPTZ NOT NULL,
  recorded_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),

  CONSTRAINT chk_identity_change_operator
    CHECK (set_by = 'RULE' OR btrim(operator_id) <> '')
);

CREATE INDEX idx_identity_change_track ON identity_change (track_id, id);

-- Stops mistakes and the application itself. Someone with the owner role can still remove the
-- trigger; the hash chain of Sub-Task 3.6.4 makes that visible.
CREATE FUNCTION reject_identity_change_edit() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
  RAISE EXCEPTION 'identity_change is append-only: % refused', TG_OP;
END;
$$;

CREATE TRIGGER identity_change_append_only
  BEFORE UPDATE OR DELETE OR TRUNCATE ON identity_change
  FOR EACH STATEMENT EXECUTE FUNCTION reject_identity_change_edit();
