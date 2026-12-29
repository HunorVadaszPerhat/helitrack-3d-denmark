-- HeliTrack 3D Denmark - V1 Initial Spatial Schema (Sub-Task 1.2.4)
-- Creates the core surveillance_source, aircraft, and position_report tables
-- using PostGIS geometry(PointZ, 4326) and database-level validation constraints
-- aligned with HT-DOM-01, HT-DOM-02, and HT-DOM-03.

CREATE TABLE surveillance_source (
  source_id   VARCHAR(64) PRIMARY KEY,
  provenance  VARCHAR(16) NOT NULL,
  description TEXT,
  created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  CONSTRAINT chk_surveillance_source_id_nonblank
    CHECK (btrim(source_id) <> '' AND source_id = lower(source_id)),
  CONSTRAINT chk_surveillance_source_provenance
    CHECK (provenance IN ('LIVE', 'SIMULATED', 'REPLAY'))
);

CREATE TABLE aircraft (
  icao24               VARCHAR(6) PRIMARY KEY,
  last_callsign        VARCHAR(8),
  icao_type_designator VARCHAR(8),
  emitter_category     SMALLINT,
  first_seen_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  last_seen_at         TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  CONSTRAINT chk_aircraft_icao24_hex
    CHECK (icao24 ~ '^[0-9A-F]{6}$' AND icao24 NOT IN ('000000', 'FFFFFF')),
  CONSTRAINT chk_aircraft_last_callsign
    CHECK (last_callsign IS NULL OR last_callsign ~ '^[A-Z0-9]{1,8}$'),
  CONSTRAINT chk_aircraft_emitter_category
    CHECK (emitter_category IS NULL OR (emitter_category >= 0 AND emitter_category <= 20))
);

CREATE TABLE position_report (
  id                           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  icao24                       VARCHAR(6) NOT NULL REFERENCES aircraft (icao24),
  source_id                    VARCHAR(64) NOT NULL REFERENCES surveillance_source (source_id),
  time_of_applicability        TIMESTAMPTZ NOT NULL,
  time_of_receipt              TIMESTAMPTZ NOT NULL,
  -- 3D WGS-84 point (X = longitude deg, Y = latitude deg, Z = vertical coordinate in metres).
  position                     geometry(PointZ, 4326) NOT NULL,
  -- Vertical datum of the Z coordinate stored in `position` (HT-DOM-02).
  position_z_reference         VARCHAR(32) NOT NULL,
  pressure_altitude_value      DOUBLE PRECISION,
  pressure_altitude_unit       VARCHAR(16),
  pressure_altitude_reference  VARCHAR(32),
  geometric_altitude_value     DOUBLE PRECISION,
  geometric_altitude_unit      VARCHAR(16),
  geometric_altitude_reference VARCHAR(32),
  callsign                     VARCHAR(8),
  squawk                       VARCHAR(4),
  ground_speed_knots           DOUBLE PRECISION,
  true_track_deg               DOUBLE PRECISION,
  nic                          SMALLINT,
  nac_p                        SMALLINT,
  sil                          SMALLINT,
  on_ground                    BOOLEAN NOT NULL DEFAULT FALSE,

  -- Natural key prevents duplicate positions for the same aircraft, source, and applicability time (HT-DOM-03).
  CONSTRAINT uq_position_report_natural_key
    UNIQUE (icao24, source_id, time_of_applicability),

  CONSTRAINT chk_position_report_z_reference
    CHECK (position_z_reference IN (
      'STANDARD_PRESSURE_1013_25_HPA',
      'WGS84_ELLIPSOID',
      'MEAN_SEA_LEVEL',
      'GROUND_LEVEL'
    )),

  -- Every stored pressure altitude must carry its unit and standard-pressure reference (HT-DOM-02).
  -- Explicit IS NOT NULL guards prevent SQL three-valued logic (UNKNOWN) from bypassing CHECK.
  CONSTRAINT chk_position_report_pressure_alt_complete
    CHECK (
      (pressure_altitude_value IS NULL
        AND pressure_altitude_unit IS NULL
        AND pressure_altitude_reference IS NULL)
      OR
      (pressure_altitude_value IS NOT NULL
        AND pressure_altitude_unit IS NOT NULL
        AND pressure_altitude_unit IN ('FEET', 'METRES')
        AND pressure_altitude_reference IS NOT NULL
        AND pressure_altitude_reference = 'STANDARD_PRESSURE_1013_25_HPA')
    ),

  -- Every stored geometric altitude must carry its unit and a non-pressure geometric reference (HT-DOM-02).
  CONSTRAINT chk_position_report_geometric_alt_complete
    CHECK (
      (geometric_altitude_value IS NULL
        AND geometric_altitude_unit IS NULL
        AND geometric_altitude_reference IS NULL)
      OR
      (geometric_altitude_value IS NOT NULL
        AND geometric_altitude_unit IS NOT NULL
        AND geometric_altitude_unit IN ('FEET', 'METRES')
        AND geometric_altitude_reference IS NOT NULL
        AND geometric_altitude_reference IN ('WGS84_ELLIPSOID', 'MEAN_SEA_LEVEL', 'GROUND_LEVEL'))
    ),

  -- Defense-in-depth range checks mirroring the domain model (HT-DOM-01).
  CONSTRAINT chk_position_report_callsign
    CHECK (callsign IS NULL OR callsign ~ '^[A-Z0-9]{1,8}$'),
  CONSTRAINT chk_position_report_squawk
    CHECK (squawk IS NULL OR squawk ~ '^[0-7]{4}$'),
  CONSTRAINT chk_position_report_ground_speed
    CHECK (ground_speed_knots IS NULL OR (ground_speed_knots >= 0.0 AND ground_speed_knots <= 1000.0)),
  CONSTRAINT chk_position_report_true_track
    CHECK (true_track_deg IS NULL OR (true_track_deg >= 0.0 AND true_track_deg < 360.0)),
  CONSTRAINT chk_position_report_nic
    CHECK (nic IS NULL OR (nic >= 0 AND nic <= 11)),
  CONSTRAINT chk_position_report_nac_p
    CHECK (nac_p IS NULL OR (nac_p >= 0 AND nac_p <= 11)),
  CONSTRAINT chk_position_report_sil
    CHECK (sil IS NULL OR (sil >= 0 AND sil <= 3))
);
