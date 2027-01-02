-- HeliTrack 3D Denmark - V11 Last known position and search area (Sub-Task 3.5.4)

-- The newest position of each offshore flight in the air picture, which itself is only in memory.
-- Not append-only: one row for each flight, replaced every second while the aircraft is seen. What
-- is left at the end is its last known position.
CREATE TABLE offshore_seen_position (
  flight_id           UUID PRIMARY KEY,
  latitude            DOUBLE PRECISION NOT NULL CHECK (latitude BETWEEN -90 AND 90),
  longitude           DOUBLE PRECISION NOT NULL CHECK (longitude BETWEEN -180 AND 180),
  seen_at             TIMESTAMPTZ NOT NULL,
  icao24              CHAR(6) NOT NULL,
  ground_speed_knots  DOUBLE PRECISION
) WITH (fillfactor = 50);

-- What operators have entered for a search. Each entry replaces the one before, and all are kept.
CREATE TABLE offshore_search (
  flight_id            UUID NOT NULL,
  entry                INTEGER NOT NULL CHECK (entry >= 1),
  search_object        VARCHAR(16) NOT NULL CHECK (search_object IN ('LIFE_RAFT', 'PERSON_IN_WATER')),
  wind_from_degrees    DOUBLE PRECISION,
  wind_knots           DOUBLE PRECISION,
  current_towards_degrees DOUBLE PRECISION,
  current_knots        DOUBLE PRECISION,
  latitude             DOUBLE PRECISION CHECK (latitude BETWEEN -90 AND 90),
  longitude            DOUBLE PRECISION CHECK (longitude BETWEEN -180 AND 180),
  position_at          TIMESTAMPTZ,
  position_error_nm    DOUBLE PRECISION,
  entered_by           VARCHAR(64) NOT NULL,
  entered_at           TIMESTAMPTZ NOT NULL,
  recorded_at          TIMESTAMPTZ NOT NULL DEFAULT NOW(),

  PRIMARY KEY (flight_id, entry),
  CONSTRAINT chk_offshore_search_wind CHECK (num_nulls(wind_from_degrees, wind_knots) IN (0, 2)),
  CONSTRAINT chk_offshore_search_current
    CHECK (num_nulls(current_towards_degrees, current_knots) IN (0, 2)),
  CONSTRAINT chk_offshore_search_position
    CHECK (num_nulls(latitude, longitude, position_at, position_error_nm) IN (0, 4))
);

CREATE TRIGGER offshore_search_append_only
  BEFORE UPDATE OR DELETE OR TRUNCATE ON offshore_search
  FOR EACH STATEMENT EXECUTE FUNCTION reject_edit();
