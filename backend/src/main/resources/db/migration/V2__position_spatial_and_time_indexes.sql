-- HeliTrack 3D Denmark - V2 Spatial and Temporal Indexes (Sub-Task 1.2.4)
-- Additive, backward-compatible migration adding the PostGIS GiST index for bounding-box
-- queries (e.g., around Kastrup EKCH) and b-tree indexes for per-aircraft/time lookups.

CREATE INDEX idx_position_report_position_gist
  ON position_report
  USING GIST (position);

CREATE INDEX idx_position_report_aircraft_source_time
  ON position_report (icao24, source_id, time_of_applicability DESC);

CREATE INDEX idx_position_report_time_of_applicability
  ON position_report (time_of_applicability DESC);
