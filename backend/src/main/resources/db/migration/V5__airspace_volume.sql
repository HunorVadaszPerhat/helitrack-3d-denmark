-- HeliTrack 3D Denmark - V5 Versioned Danish Airspace Volumes (Sub-Task 2.5.1, HT-AIR-02, HT-AIR-03)
-- Stores 3D airspace volumes with mandatory vertical datums, UTC activity schedules, and AIRAC
-- cycle validity windows. Real AIP Denmark geometry stays in a private repository; public builds
-- load invented synthetic areas with the exact same schema.

CREATE TABLE airspace_volume (
  id                BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  designator        VARCHAR(32) NOT NULL,
  name              VARCHAR(128) NOT NULL,
  airspace_type     VARCHAR(32) NOT NULL,
  airspace_class    VARCHAR(16) NOT NULL,
  boundary          geometry(Polygon, 4326) NOT NULL,
  lower_limit_value DOUBLE PRECISION NOT NULL,
  lower_limit_datum VARCHAR(16) NOT NULL,
  upper_limit_value DOUBLE PRECISION NOT NULL,
  upper_limit_datum VARCHAR(16) NOT NULL,
  always_active     BOOLEAN NOT NULL DEFAULT TRUE,
  active_from_utc   TIME,
  active_until_utc  TIME,
  active_days       VARCHAR(64),
  activity_notes    VARCHAR(128) NOT NULL,
  airac_cycle       VARCHAR(16) NOT NULL,
  effective_from    DATE NOT NULL,
  effective_until   DATE,
  synthetic         BOOLEAN NOT NULL DEFAULT TRUE,
  loaded_at         TIMESTAMPTZ NOT NULL DEFAULT NOW(),

  CONSTRAINT uq_airspace_designator_cycle
    UNIQUE (designator, airac_cycle),

  CONSTRAINT chk_airspace_type
    CHECK (airspace_type IN (
      'CTR', 'TMA', 'RESTRICTED', 'DANGER', 'MILITARY', 'HELICOPTER_ZONE'
    )),

  CONSTRAINT chk_airspace_class
    CHECK (airspace_class IN ('A', 'B', 'C', 'D', 'E', 'F', 'G', 'UNCLASSIFIED')),

  CONSTRAINT chk_airspace_lower_datum
    CHECK (lower_limit_datum IN ('SFC', 'AGL', 'AMSL', 'FL')),

  CONSTRAINT chk_airspace_upper_datum
    CHECK (upper_limit_datum IN ('SFC', 'AGL', 'AMSL', 'FL', 'UNL')),

  CONSTRAINT chk_airspace_validity_order
    CHECK (effective_until IS NULL OR effective_until > effective_from)
);

CREATE INDEX idx_airspace_boundary_gist
  ON airspace_volume
  USING GIST (boundary);

CREATE INDEX idx_airspace_validity
  ON airspace_volume (effective_from, effective_until);
