-- HeliTrack 3D Denmark - V10 Alerting phases of offshore flights (Sub-Task 3.5.3)

-- First unsuccessful attempt to call the aircraft since it was last heard.
ALTER TABLE offshore_flight
  ADD COLUMN no_contact_since TIMESTAMPTZ,
  DROP CONSTRAINT offshore_flight_report_check,
  ADD CONSTRAINT offshore_flight_report_check CHECK (report IN (
    'POSITION', 'LANDING', 'TAKE_OFF', 'OPERATIONS_NORMAL', 'RADAR_SERVICE_ON', 'RADAR_SERVICE_OFF',
    'CONFIRMED_SAFE', 'NO_CONTACT'));

-- One row for each phase that has started. It follows from the flight and the clock, so after a
-- restart the same row is found again, and stored only once. A phase ends with the next version of
-- the flight in which the aircraft was heard or has arrived.
CREATE TABLE offshore_phase (
  flight_id    UUID NOT NULL,
  phase        VARCHAR(16) NOT NULL CHECK (phase IN ('UNCERTAINTY', 'ALERT', 'DISTRESS')),
  started_at   TIMESTAMPTZ NOT NULL,
  cause        VARCHAR(16) NOT NULL CHECK (cause IN ('MISSED_CALL', 'NO_CONTACT', 'FUEL')),
  expected_at  TIMESTAMPTZ NOT NULL,          -- when the missing call was due
  version      INTEGER NOT NULL,              -- of the flight at that time
  noticed_at   TIMESTAMPTZ NOT NULL,          -- later than started_at if the service was down
  recorded_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),

  PRIMARY KEY (flight_id, phase, started_at),
  FOREIGN KEY (flight_id, version) REFERENCES offshore_flight (flight_id, version)
);

CREATE TRIGGER offshore_phase_append_only
  BEFORE UPDATE OR DELETE OR TRUNCATE ON offshore_phase
  FOR EACH STATEMENT EXECUTE FUNCTION reject_edit();
