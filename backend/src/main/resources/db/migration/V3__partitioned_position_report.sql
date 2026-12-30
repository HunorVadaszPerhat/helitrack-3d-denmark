-- HeliTrack 3D Denmark - V3 Daily Time-Partitioned Position Store (Sub-Task 2.2.1, ADR-0007)
-- Converts `position_report` into a native PostgreSQL 17 RANGE-partitioned table by UTC day
-- on `time_of_applicability`, with BRIN on time, GiST on 3D position, natural-key uniqueness,
-- and SQL helpers for automatic daily partition creation and >= 48-hour retention expiry (HT-TRL-01).

ALTER TABLE position_report RENAME TO position_report_legacy;
ALTER TABLE position_report_legacy DROP CONSTRAINT IF EXISTS uq_position_report_natural_key;
DROP INDEX IF EXISTS idx_position_report_position_gist;
DROP INDEX IF EXISTS idx_position_report_aircraft_source_time;
DROP INDEX IF EXISTS idx_position_report_time_of_applicability;

CREATE TABLE position_report (
  id                           BIGINT GENERATED ALWAYS AS IDENTITY NOT NULL,
  icao24                       VARCHAR(6) NOT NULL REFERENCES aircraft (icao24),
  source_id                    VARCHAR(64) NOT NULL REFERENCES surveillance_source (source_id),
  time_of_applicability        TIMESTAMPTZ NOT NULL,
  time_of_receipt              TIMESTAMPTZ NOT NULL,
  position                     geometry(PointZ, 4326) NOT NULL,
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

  PRIMARY KEY (id, time_of_applicability),

  -- Natural key prevents duplicate positions for the same aircraft, source, and applicability time.
  CONSTRAINT uq_position_report_natural_key
    UNIQUE (icao24, source_id, time_of_applicability),

  CONSTRAINT chk_position_report_z_reference
    CHECK (position_z_reference IN (
      'STANDARD_PRESSURE_1013_25_HPA',
      'WGS84_ELLIPSOID',
      'MEAN_SEA_LEVEL',
      'GROUND_LEVEL'
    )),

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
) PARTITION BY RANGE (time_of_applicability);

-- Partitioned indexes automatically inherited by every daily child partition:
-- 1. BRIN on time_of_applicability (tiny footprint for append-mostly surveillance streams).
CREATE INDEX idx_position_report_time_brin
  ON position_report
  USING BRIN (time_of_applicability);

-- 2. GiST on 3D WGS-84 position for fast spatial bounding-box and radius queries.
CREATE INDEX idx_position_report_position_gist
  ON position_report
  USING GIST (position);

-- 3. B-tree on (icao24, source_id, time_of_applicability DESC) for per-aircraft trail queries.
CREATE INDEX idx_position_report_aircraft_source_time
  ON position_report (icao24, source_id, time_of_applicability DESC);

-- Default safety partition guarantees unexpected historical/out-of-window rows never fail ingest.
CREATE TABLE position_report_default
  PARTITION OF position_report DEFAULT;

ALTER INDEX position_report_default_position_idx
  RENAME TO idx_position_report_position_gist_default;

-- Migrate any pre-existing rows from V1/V2 into the partitioned table, then drop the legacy table.
INSERT INTO position_report (
  icao24,
  source_id,
  time_of_applicability,
  time_of_receipt,
  position,
  position_z_reference,
  pressure_altitude_value,
  pressure_altitude_unit,
  pressure_altitude_reference,
  geometric_altitude_value,
  geometric_altitude_unit,
  geometric_altitude_reference,
  callsign,
  squawk,
  ground_speed_knots,
  true_track_deg,
  nic,
  nac_p,
  sil,
  on_ground
)
SELECT
  icao24,
  source_id,
  time_of_applicability,
  time_of_receipt,
  position,
  position_z_reference,
  pressure_altitude_value,
  pressure_altitude_unit,
  pressure_altitude_reference,
  geometric_altitude_value,
  geometric_altitude_unit,
  geometric_altitude_reference,
  callsign,
  squawk,
  ground_speed_knots,
  true_track_deg,
  nic,
  nac_p,
  sil,
  on_ground
FROM position_report_legacy;

DROP TABLE position_report_legacy;

-- Helper: idempotently creates one UTC daily partition `position_report_YYYY_MM_DD`.
CREATE OR REPLACE FUNCTION ensure_position_report_partition(p_day DATE)
RETURNS TEXT
LANGUAGE plpgsql
AS $$
DECLARE
  v_schema    TEXT := current_schema();
  v_part_name TEXT := 'position_report_' || to_char(p_day, 'YYYY_MM_DD');
  v_start_ts  TIMESTAMPTZ := make_timestamptz(
    extract(year FROM p_day)::INT,
    extract(month FROM p_day)::INT,
    extract(day FROM p_day)::INT,
    0, 0, 0, 'UTC'
  );
  v_end_ts    TIMESTAMPTZ := v_start_ts + INTERVAL '1 day';
BEGIN
  EXECUTE format(
    'CREATE TABLE IF NOT EXISTS %I.%I PARTITION OF %I.position_report FOR VALUES FROM (%L) TO (%L)',
    v_schema, v_part_name, v_schema, v_start_ts, v_end_ts
  );
  RETURN v_part_name;
END;
$$;

-- Helper: drops daily partitions whose entire UTC day is strictly older than p_now - p_retention_hours.
-- Enforces the HT-TRL-01 48-hour minimum retention floor at the database level.
CREATE OR REPLACE FUNCTION drop_expired_position_report_partitions(
  p_retention_hours INTEGER,
  p_now             TIMESTAMPTZ DEFAULT NOW()
)
RETURNS TEXT[]
LANGUAGE plpgsql
AS $$
DECLARE
  v_schema     TEXT := current_schema();
  v_cutoff     TIMESTAMPTZ;
  v_rec        RECORD;
  v_day        DATE;
  v_day_end    TIMESTAMPTZ;
  v_dropped    TEXT[] := ARRAY[]::TEXT[];
BEGIN
  IF p_retention_hours IS NULL OR p_retention_hours < 48 THEN
    RAISE EXCEPTION 'Retention must be at least 48 hours (HT-TRL-01), got: %', p_retention_hours;
  END IF;

  v_cutoff := p_now - make_interval(hours => p_retention_hours);

  FOR v_rec IN
    SELECT c.relname AS part_name
    FROM pg_inherits i
    JOIN pg_class c ON c.oid = i.inhrelid
    JOIN pg_class p ON p.oid = i.inhparent
    JOIN pg_namespace n ON n.oid = c.relnamespace
    WHERE n.nspname = v_schema
      AND p.relname = 'position_report'
      AND c.relname ~ '^position_report_[0-9]{4}_[0-9]{2}_[0-9]{2}$'
    ORDER BY c.relname
  LOOP
    v_day := to_date(substring(v_rec.part_name FROM 17 FOR 10), 'YYYY_MM_DD');
    v_day_end := make_timestamptz(
      extract(year FROM v_day)::INT,
      extract(month FROM v_day)::INT,
      extract(day FROM v_day)::INT,
      0, 0, 0, 'UTC'
    ) + INTERVAL '1 day';

    -- Only drop once the ENTIRE UTC day has passed the retention cutoff (never truncates < 48 h).
    IF v_day_end <= v_cutoff THEN
      EXECUTE format('DROP TABLE IF EXISTS %I.%I', v_schema, v_rec.part_name);
      v_dropped := array_append(v_dropped, v_rec.part_name);
    END IF;
  END LOOP;

  RETURN v_dropped;
END;
$$;
