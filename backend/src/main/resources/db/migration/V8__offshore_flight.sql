-- HeliTrack 3D Denmark - V8 Offshore flights (Sub-Task 3.5.1)
-- One row for every version of a flight, from the first plan to the arrival message. Rows are only
-- ever added. The newest version of a flight is its present state.
--
-- HT-OFF-03: people_on_board is a number. There is no column for a name, and there must never be one.

CREATE TABLE offshore_flight (
  flight_id          UUID NOT NULL,
  version            INTEGER NOT NULL CHECK (version >= 1),   -- two operators cannot both make the same one
  status             VARCHAR(16) NOT NULL
    CHECK (status IN ('PLANNED', 'ACTIVE', 'ARRIVED', 'CANCELLED')),
  callsign           VARCHAR(8) NOT NULL,
  provenance         VARCHAR(16) NOT NULL CHECK (provenance IN ('LIVE', 'SIMULATED')),
  planned_departure  TIMESTAMPTZ NOT NULL,
  endurance_minutes  INTEGER CHECK (endurance_minutes BETWEEN 1 AND 1440),
  people_on_board    INTEGER CHECK (people_on_board BETWEEN 1 AND 99),
  departed_at        TIMESTAMPTZ,
  closed_at          TIMESTAMPTZ,
  changed_by         VARCHAR(64) NOT NULL CHECK (btrim(changed_by) <> ''),
  changed_at         TIMESTAMPTZ NOT NULL,
  recorded_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),

  PRIMARY KEY (flight_id, version),
  -- The application checks this too. Here it also holds for a mistake in the application.
  CONSTRAINT chk_offshore_flight_complete
    CHECK (status NOT IN ('ACTIVE', 'ARRIVED')
           OR (endurance_minutes IS NOT NULL AND people_on_board IS NOT NULL)),
  CONSTRAINT chk_offshore_flight_departed
    CHECK ((status IN ('ACTIVE', 'ARRIVED')) = (departed_at IS NOT NULL)),
  CONSTRAINT chk_offshore_flight_closed
    CHECK ((status IN ('ARRIVED', 'CANCELLED')) = (closed_at IS NOT NULL))
);

-- The route of that version. Stop 0 is the departure.
CREATE TABLE offshore_flight_stop (
  flight_id               UUID NOT NULL,
  version                 INTEGER NOT NULL,
  stop                    INTEGER NOT NULL CHECK (stop >= 0),
  kind                    VARCHAR(16) NOT NULL CHECK (kind IN ('AERODROME', 'HELIDECK', 'POINT')),
  name                    VARCHAR(32) NOT NULL,
  latitude                DOUBLE PRECISION NOT NULL CHECK (latitude BETWEEN -90 AND 90),
  longitude               DOUBLE PRECISION NOT NULL CHECK (longitude BETWEEN -180 AND 180),
  minutes_from_departure  INTEGER NOT NULL CHECK (minutes_from_departure >= 0),

  PRIMARY KEY (flight_id, version, stop),
  FOREIGN KEY (flight_id, version) REFERENCES offshore_flight (flight_id, version)
);

-- As in V7: stops mistakes and the application itself, not someone with the owner role.
CREATE FUNCTION reject_edit() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
  RAISE EXCEPTION '% is append-only: % refused', TG_TABLE_NAME, TG_OP;
END;
$$;

CREATE TRIGGER offshore_flight_append_only
  BEFORE UPDATE OR DELETE OR TRUNCATE ON offshore_flight
  FOR EACH STATEMENT EXECUTE FUNCTION reject_edit();

CREATE TRIGGER offshore_flight_stop_append_only
  BEFORE UPDATE OR DELETE OR TRUNCATE ON offshore_flight_stop
  FOR EACH STATEMENT EXECUTE FUNCTION reject_edit();
