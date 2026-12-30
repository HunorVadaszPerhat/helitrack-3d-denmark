-- HeliTrack 3D Denmark - V6 Offshore Wind Turbine Obstacles (Sub-Task 2.6.1, HT-OBS-01, HT-OBS-02)
-- Stores wind turbine register data imported from the Danish Energy Agency (Energistyrelsen)
-- in both WGS-84 (EPSG:4326) and projected ETRS89 / UTM zone 32N (EPSG:25832) metres.
-- Unknown heights coded as 0.1 m by the DEA register are rejected for required dimensions
-- (hub_height_m, rotor_diameter_m) and stored as NULL for foundation_top_m (never coerced to 0).

CREATE TABLE wind_turbine_obstacle (
  id                BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  gsrn_id           VARCHAR(32) NOT NULL,
  wind_farm_name    VARCHAR(128) NOT NULL,
  offshore          BOOLEAN NOT NULL DEFAULT TRUE,
  location_wgs84    geometry(Point, 4326) NOT NULL,
  location_utm32    geometry(Point, 25832) NOT NULL,
  hub_height_m      DOUBLE PRECISION NOT NULL,
  rotor_diameter_m  DOUBLE PRECISION NOT NULL,
  foundation_top_m  DOUBLE PRECISION,
  data_source       VARCHAR(128) NOT NULL,
  register_date     DATE NOT NULL,
  loaded_at         TIMESTAMPTZ NOT NULL DEFAULT NOW(),

  CONSTRAINT uq_wind_turbine_gsrn
    UNIQUE (gsrn_id),

  CONSTRAINT chk_turbine_hub_height_known
    CHECK (hub_height_m > 0.1),

  CONSTRAINT chk_turbine_rotor_diameter_known
    CHECK (rotor_diameter_m > 0.1),

  CONSTRAINT chk_turbine_foundation_not_sentinel
    CHECK (foundation_top_m IS NULL OR foundation_top_m > 0.1)
);

CREATE INDEX idx_wind_turbine_wgs84_gist
  ON wind_turbine_obstacle
  USING GIST (location_wgs84);

CREATE INDEX idx_wind_turbine_utm32_gist
  ON wind_turbine_obstacle
  USING GIST (location_utm32);

CREATE INDEX idx_wind_turbine_farm
  ON wind_turbine_obstacle (wind_farm_name, offshore);
