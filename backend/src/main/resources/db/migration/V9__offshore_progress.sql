-- HeliTrack 3D Denmark - V9 Progress of offshore flights (Sub-Task 3.5.2)
-- Each report from the crew is one more version of the flight, so the log alone tells what happened.
-- Rows from before this migration keep NULL: their only report was the take-off.

ALTER TABLE offshore_flight
  ADD COLUMN cruise_knots   INTEGER CHECK (cruise_knots BETWEEN 50 AND 200),
  -- What this version records. NULL for plans, changes, the first take-off and the arrival.
  ADD COLUMN report         VARCHAR(24) CHECK (report IN (
    'POSITION', 'LANDING', 'TAKE_OFF', 'OPERATIONS_NORMAL', 'RADAR_SERVICE_ON', 'RADAR_SERVICE_OFF')),
  ADD COLUMN last_report_at TIMESTAMPTZ,
  ADD COLUMN took_off_at    TIMESTAMPTZ,
  ADD COLUMN on_deck        BOOLEAN NOT NULL DEFAULT FALSE,
  ADD COLUMN radar_service  BOOLEAN NOT NULL DEFAULT FALSE,
  ADD COLUMN delay_seconds  INTEGER NOT NULL DEFAULT 0;

ALTER TABLE offshore_flight_stop
  ADD COLUMN reached_at TIMESTAMPTZ;
