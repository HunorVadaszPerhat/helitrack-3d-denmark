-- HeliTrack 3D Denmark - V12 Log and handover (Sub-Task 3.5.6)
-- The handover report is never stored. It is built from these tables and the ones of V8 to V11, as
-- often as somebody asks. So everything that it says has to be in an append-only table.

-- Where the aircraft was last seen when the phase started. offshore_seen_position is overwritten.
ALTER TABLE offshore_phase
  ADD COLUMN last_latitude   DOUBLE PRECISION CHECK (last_latitude BETWEEN -90 AND 90),
  ADD COLUMN last_longitude  DOUBLE PRECISION CHECK (last_longitude BETWEEN -180 AND 180),
  ADD COLUMN last_seen_at    TIMESTAMPTZ,
  ADD CONSTRAINT chk_offshore_phase_last_seen
    CHECK (num_nulls(last_latitude, last_longitude, last_seen_at) IN (0, 3)),
  ALTER COLUMN recorded_at SET DEFAULT clock_timestamp();

-- A handover cuts the log at a time. now() is when a transaction has begun, so a row that had to
-- wait for the cut would still get a time before it. clock_timestamp() is when the row is written.
ALTER TABLE offshore_flight ALTER COLUMN recorded_at SET DEFAULT clock_timestamp();
ALTER TABLE offshore_search ALTER COLUMN recorded_at SET DEFAULT clock_timestamp();

-- Who has heard the alarm. After a restart it sounds again, and is acknowledged again.
CREATE TABLE offshore_phase_acknowledged (
  flight_id        UUID NOT NULL,
  phase            VARCHAR(16) NOT NULL,
  started_at       TIMESTAMPTZ NOT NULL,
  acknowledged_by  VARCHAR(64) NOT NULL,
  acknowledged_at  TIMESTAMPTZ NOT NULL,
  recorded_at      TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),

  PRIMARY KEY (flight_id, phase, started_at, acknowledged_at),
  FOREIGN KEY (flight_id, phase, started_at) REFERENCES offshore_phase (flight_id, phase, started_at)
);

-- What operators write into the log. HT-OFF-03: the form says that names of passengers must not be
-- in it. The database cannot know.
CREATE TABLE offshore_note (
  note_id      BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  flight_id    UUID,                          -- NULL for a note that is not about one flight
  note         VARCHAR(500) NOT NULL CHECK (btrim(note) <> ''),
  written_by   VARCHAR(64) NOT NULL CHECK (btrim(written_by) <> ''),
  written_at   TIMESTAMPTZ NOT NULL,
  recorded_at  TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);

-- Each handover takes the log from where the last one has ended. So nothing is left out, and
-- nothing is in two reports.
CREATE TABLE offshore_handover (
  number          INTEGER PRIMARY KEY CHECK (number >= 1),
  log_from        TIMESTAMPTZ NOT NULL,       -- recorded_at later than this ...
  log_until       TIMESTAMPTZ NOT NULL,       -- ... and not later than this
  handed_over_by  VARCHAR(64) NOT NULL CHECK (btrim(handed_over_by) <> ''),
  taken_over_by   VARCHAR(64) NOT NULL CHECK (btrim(taken_over_by) <> ''),
  remarks         VARCHAR(2000) NOT NULL,

  CONSTRAINT chk_offshore_handover_period CHECK (log_from < log_until)
);

-- Where the active flights were last seen at that time.
CREATE TABLE offshore_handover_position (
  number              INTEGER NOT NULL REFERENCES offshore_handover (number),
  flight_id           UUID NOT NULL,
  latitude            DOUBLE PRECISION NOT NULL CHECK (latitude BETWEEN -90 AND 90),
  longitude           DOUBLE PRECISION NOT NULL CHECK (longitude BETWEEN -180 AND 180),
  seen_at             TIMESTAMPTZ NOT NULL,

  PRIMARY KEY (number, flight_id)
);

CREATE TRIGGER offshore_phase_acknowledged_append_only
  BEFORE UPDATE OR DELETE OR TRUNCATE ON offshore_phase_acknowledged
  FOR EACH STATEMENT EXECUTE FUNCTION reject_edit();
CREATE TRIGGER offshore_note_append_only
  BEFORE UPDATE OR DELETE OR TRUNCATE ON offshore_note
  FOR EACH STATEMENT EXECUTE FUNCTION reject_edit();
CREATE TRIGGER offshore_handover_append_only
  BEFORE UPDATE OR DELETE OR TRUNCATE ON offshore_handover
  FOR EACH STATEMENT EXECUTE FUNCTION reject_edit();
CREATE TRIGGER offshore_handover_position_append_only
  BEFORE UPDATE OR DELETE OR TRUNCATE ON offshore_handover_position
  FOR EACH STATEMENT EXECUTE FUNCTION reject_edit();
