package dk.helitrack.adapter.out.persistence;

import dk.helitrack.application.trail.TrailPositionReader;
import dk.helitrack.domain.model.AltitudeReference;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.trail.TrailVertex;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * PostgreSQL / PostGIS implementation of {@link TrailPositionReader} reading directly from the
 * time-partitioned {@code position_report} table with partition pruning on {@code
 * time_of_applicability} (Sub-Task 2.2.4).
 */
@Repository
public class JdbcTrailPositionReader implements TrailPositionReader {

  private static final String QUERY_SQL =
      """
      SELECT
        source_id,
        position_z_reference,
        ST_X(position) AS lon,
        ST_Y(position) AS lat,
        ST_Z(position) AS alt_m,
        time_of_applicability
      FROM position_report
      WHERE icao24 = ?
        AND time_of_applicability >= ?
        AND time_of_applicability <= ?
      ORDER BY time_of_applicability ASC
      """;

  private final JdbcTemplate jdbcTemplate;

  public JdbcTrailPositionReader(JdbcTemplate jdbcTemplate) {
    this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate must not be null");
  }

  @Override
  public List<PositionObservation> findPositions(
      Icao24 icao24, Instant fromInclusive, Instant toInclusive) {
    return jdbcTemplate.query(
        QUERY_SQL,
        (rs, rowNum) ->
            new PositionObservation(
                rs.getString("source_id"),
                AltitudeReference.valueOf(rs.getString("position_z_reference")),
                new TrailVertex(
                    rs.getDouble("lon"),
                    rs.getDouble("lat"),
                    rs.getDouble("alt_m"),
                    rs.getTimestamp("time_of_applicability").toInstant())),
        icao24.hex(),
        Timestamp.from(fromInclusive),
        Timestamp.from(toInclusive));
  }
}
