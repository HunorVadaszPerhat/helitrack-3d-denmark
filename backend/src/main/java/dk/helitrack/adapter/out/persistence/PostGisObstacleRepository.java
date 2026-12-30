package dk.helitrack.adapter.out.persistence;

import dk.helitrack.application.obstacle.ObstacleRepository;
import dk.helitrack.domain.obstacle.WindTurbine;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * PostGIS implementation of {@link ObstacleRepository} storing wind turbines in both WGS-84
 * ({@code EPSG:4326}) and ETRS89 / UTM zone 32N ({@code EPSG:25832}) (Sub-Task 2.6.1).
 */
public class PostGisObstacleRepository implements ObstacleRepository {

  private static final String UPSERT_SQL =
      """
      INSERT INTO wind_turbine_obstacle (
        gsrn_id, wind_farm_name, offshore,
        location_wgs84, location_utm32,
        hub_height_m, rotor_diameter_m, foundation_top_m,
        data_source, register_date
      ) VALUES (
        ?, ?, ?,
        ST_SetSRID(ST_MakePoint(?, ?), 4326),
        ST_SetSRID(ST_MakePoint(?, ?), 25832),
        ?, ?, ?,
        ?, ?
      )
      ON CONFLICT (gsrn_id) DO UPDATE SET
        wind_farm_name = EXCLUDED.wind_farm_name,
        offshore = EXCLUDED.offshore,
        location_wgs84 = EXCLUDED.location_wgs84,
        location_utm32 = EXCLUDED.location_utm32,
        hub_height_m = EXCLUDED.hub_height_m,
        rotor_diameter_m = EXCLUDED.rotor_diameter_m,
        foundation_top_m = EXCLUDED.foundation_top_m,
        data_source = EXCLUDED.data_source,
        register_date = EXCLUDED.register_date,
        loaded_at = NOW()
      """;

  private static final String SELECT_BASE =
      """
      SELECT
        gsrn_id, wind_farm_name, offshore,
        ST_Y(location_wgs84) AS lat,
        ST_X(location_wgs84) AS lon,
        ST_X(location_utm32) AS easting,
        ST_Y(location_utm32) AS northing,
        hub_height_m, rotor_diameter_m, foundation_top_m,
        data_source, register_date
      FROM wind_turbine_obstacle
      """;

  private final JdbcTemplate jdbcTemplate;

  public PostGisObstacleRepository(JdbcTemplate jdbcTemplate) {
    this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate must not be null");
  }

  @Override
  public int saveAll(List<WindTurbine> turbines) {
    Objects.requireNonNull(turbines, "turbines must not be null");
    int count = 0;
    for (WindTurbine t : turbines) {
      jdbcTemplate.update(
          UPSERT_SQL,
          ps -> {
            ps.setString(1, t.gsrnId());
            ps.setString(2, t.windFarmName());
            ps.setBoolean(3, t.offshore());
            ps.setDouble(4, t.longitude());
            ps.setDouble(5, t.latitude());
            ps.setDouble(6, t.utm32EastingMetres());
            ps.setDouble(7, t.utm32NorthingMetres());
            ps.setDouble(8, t.hubHeightMetres());
            ps.setDouble(9, t.rotorDiameterMetres());
            if (t.foundationTopMetres() == null) {
              ps.setNull(10, Types.DOUBLE);
            } else {
              ps.setDouble(10, t.foundationTopMetres());
            }
            ps.setString(11, t.source());
            ps.setDate(12, Date.valueOf(t.registerDate()));
          });
      count++;
    }
    return count;
  }

  @Override
  public List<WindTurbine> findAllOffshore() {
    return jdbcTemplate.query(
        SELECT_BASE + " WHERE offshore = TRUE ORDER BY wind_farm_name ASC, gsrn_id ASC",
        (rs, rowNum) -> mapRow(rs));
  }

  @Override
  public Optional<WindTurbine> findByGsrnId(String gsrnId) {
    if (gsrnId == null || gsrnId.isBlank()) {
      return Optional.empty();
    }
    List<WindTurbine> results =
        jdbcTemplate.query(
            SELECT_BASE + " WHERE gsrn_id = ?", (rs, rowNum) -> mapRow(rs), gsrnId.trim());
    return results.isEmpty() ? Optional.empty() : Optional.of(results.getFirst());
  }

  @Override
  public int count() {
    Integer total = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM wind_turbine_obstacle", Integer.class);
    return total == null ? 0 : total;
  }

  private static WindTurbine mapRow(ResultSet rs) throws SQLException {
    Double foundationTop = rs.getObject("foundation_top_m", Double.class);
    return new WindTurbine(
        rs.getString("gsrn_id"),
        rs.getString("wind_farm_name"),
        rs.getBoolean("offshore"),
        rs.getDouble("lat"),
        rs.getDouble("lon"),
        rs.getDouble("easting"),
        rs.getDouble("northing"),
        rs.getDouble("hub_height_m"),
        rs.getDouble("rotor_diameter_m"),
        foundationTop,
        rs.getString("data_source"),
        rs.getDate("register_date").toLocalDate());
  }
}
