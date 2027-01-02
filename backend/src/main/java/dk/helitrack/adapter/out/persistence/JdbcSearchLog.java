package dk.helitrack.adapter.out.persistence;

import dk.helitrack.application.offshore.SearchLog;
import dk.helitrack.application.offshore.SeenPosition;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.offshore.SearchConditions;
import dk.helitrack.domain.offshore.SearchConditions.Current;
import dk.helitrack.domain.offshore.SearchConditions.Position;
import dk.helitrack.domain.offshore.SearchConditions.Wind;
import dk.helitrack.domain.offshore.SearchObject;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Last seen positions, and what operators have entered for a search (Sub-Task 3.5.4). */
@Repository
public class JdbcSearchLog implements SearchLog {

  private final JdbcTemplate jdbcTemplate;

  public JdbcSearchLog(JdbcTemplate jdbcTemplate) {
    this.jdbcTemplate = jdbcTemplate;
  }

  @Override
  public void saveSeen(UUID flightId, SeenPosition seen) {
    jdbcTemplate.update(
        """
        INSERT INTO offshore_seen_position (
          flight_id, latitude, longitude, seen_at, icao24, ground_speed_knots
        ) VALUES (?, ?, ?, ?, ?, ?)
        ON CONFLICT (flight_id) DO UPDATE SET
          latitude = excluded.latitude,
          longitude = excluded.longitude,
          seen_at = excluded.seen_at,
          icao24 = excluded.icao24,
          ground_speed_knots = excluded.ground_speed_knots
        WHERE offshore_seen_position.seen_at < excluded.seen_at
        """,
        flightId,
        seen.position().latitudeDegrees(),
        seen.position().longitudeDegrees(),
        utc(seen.at()),
        seen.icao24(),
        seen.groundSpeedKnots());
  }

  @Override
  public Optional<SeenPosition> findSeen(UUID flightId) {
    return jdbcTemplate
        .query(
            "SELECT * FROM offshore_seen_position WHERE flight_id = ?",
            (rs, row) ->
                new SeenPosition(
                    position(rs),
                    instant(rs, "seen_at"),
                    rs.getString("icao24"),
                    rs.getObject("ground_speed_knots", Double.class)),
            flightId)
        .stream()
        .findFirst();
  }

  @Override
  public boolean append(UUID flightId, SearchConditions conditions) {
    Wind wind = conditions.wind();
    Current current = conditions.current();
    Position position = conditions.position();
    return jdbcTemplate.update(
            """
            INSERT INTO offshore_search (
              flight_id, entry, search_object, wind_from_degrees, wind_knots,
              current_towards_degrees, current_knots, latitude, longitude, position_at,
              position_error_nm, entered_by, entered_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (flight_id, entry) DO NOTHING
            """,
            flightId,
            conditions.entry(),
            conditions.object().name(),
            wind == null ? null : wind.fromDegrees(),
            wind == null ? null : wind.knots(),
            current == null ? null : current.towardsDegrees(),
            current == null ? null : current.knots(),
            position == null ? null : position.position().latitudeDegrees(),
            position == null ? null : position.position().longitudeDegrees(),
            position == null ? null : utc(position.at()),
            position == null ? null : position.errorNm(),
            conditions.enteredBy(),
            utc(conditions.enteredAt()))
        == 1;
  }

  @Override
  public Optional<SearchConditions> findNewestConditions(UUID flightId) {
    return jdbcTemplate
        .query(
            "SELECT * FROM offshore_search WHERE flight_id = ? ORDER BY entry DESC LIMIT 1",
            (rs, row) -> conditions(rs),
            flightId)
        .stream()
        .findFirst();
  }

  private static SearchConditions conditions(ResultSet rs) throws SQLException {
    return new SearchConditions(
        rs.getInt("entry"),
        SearchObject.valueOf(rs.getString("search_object")),
        rs.getObject("wind_knots") == null
            ? null
            : new Wind(rs.getDouble("wind_from_degrees"), rs.getDouble("wind_knots")),
        rs.getObject("current_knots") == null
            ? null
            : new Current(rs.getDouble("current_towards_degrees"), rs.getDouble("current_knots")),
        rs.getObject("position_at") == null
            ? null
            : new Position(
                position(rs), instant(rs, "position_at"), rs.getDouble("position_error_nm")),
        rs.getString("entered_by"),
        instant(rs, "entered_at"));
  }

  private static Wgs84Position position(ResultSet rs) throws SQLException {
    return Wgs84Position.of(rs.getDouble("latitude"), rs.getDouble("longitude"));
  }

  private static OffsetDateTime utc(Instant instant) {
    return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  private static Instant instant(ResultSet rs, String column) throws SQLException {
    return rs.getObject(column, OffsetDateTime.class).toInstant();
  }
}
