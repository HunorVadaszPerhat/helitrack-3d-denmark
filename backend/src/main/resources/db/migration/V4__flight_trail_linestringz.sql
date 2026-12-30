-- HeliTrack 3D Denmark - V4 3D Flight Trails in PostGIS (Sub-Task 2.2.2, HT-TRL-02)
-- Stores one 3D WGS-84 LineStringZ per continuous flight-leg segment, strictly split
-- whenever surveillance data is missing for longer than the configured maximum gap.

CREATE TABLE flight_trail (
  id                 BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  icao24             VARCHAR(6) NOT NULL REFERENCES aircraft (icao24),
  source_id          VARCHAR(64) NOT NULL REFERENCES surveillance_source (source_id),
  started_at         TIMESTAMPTZ NOT NULL,
  ended_at           TIMESTAMPTZ NOT NULL,
  point_count        INTEGER NOT NULL,
  vertical_reference VARCHAR(32) NOT NULL,
  geom               geometry(LineStringZ, 4326) NOT NULL,
  built_at           TIMESTAMPTZ NOT NULL DEFAULT NOW(),

  CONSTRAINT uq_flight_trail_segment
    UNIQUE (icao24, source_id, started_at, ended_at),

  CONSTRAINT chk_flight_trail_time_order
    CHECK (ended_at >= started_at),

  CONSTRAINT chk_flight_trail_point_count
    CHECK (point_count >= 2),

  CONSTRAINT chk_flight_trail_vertical_reference
    CHECK (vertical_reference IN (
      'STANDARD_PRESSURE_1013_25_HPA',
      'WGS84_ELLIPSOID',
      'MEAN_SEA_LEVEL',
      'GROUND_LEVEL'
    ))
);

CREATE INDEX idx_flight_trail_geom_gist
  ON flight_trail
  USING GIST (geom);

CREATE INDEX idx_flight_trail_aircraft_time
  ON flight_trail (icao24, started_at DESC, ended_at DESC);
