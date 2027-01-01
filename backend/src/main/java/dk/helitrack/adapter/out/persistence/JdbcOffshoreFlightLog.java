package dk.helitrack.adapter.out.persistence;

import dk.helitrack.application.offshore.OffshoreFlightLog;
import dk.helitrack.domain.model.Callsign;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.offshore.FlightPlan;
import dk.helitrack.domain.offshore.OffshoreFlight;
import dk.helitrack.domain.offshore.OffshoreFlight.Status;
import dk.helitrack.domain.offshore.Place;
import dk.helitrack.domain.offshore.RouteStop;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Offshore flights in append-only tables, one row for each version (Sub-Task 3.5.1). */
@Repository
public class JdbcOffshoreFlightLog implements OffshoreFlightLog {

  private static final String COLUMNS =
      """
      f.flight_id, f.version, f.status, f.callsign, f.provenance, f.planned_departure,
      f.endurance_minutes, f.people_on_board, f.departed_at, f.closed_at, f.changed_by,
      f.changed_at, s.kind, s.name, s.latitude, s.longitude, s.minutes_from_departure
      """;

  private final JdbcTemplate jdbcTemplate;

  public JdbcOffshoreFlightLog(JdbcTemplate jdbcTemplate) {
    this.jdbcTemplate = jdbcTemplate;
  }

  @Override
  @Transactional
  public boolean append(OffshoreFlight flight) {
    FlightPlan plan = flight.plan();
    int added =
        jdbcTemplate.update(
            """
            INSERT INTO offshore_flight (
              flight_id, version, status, callsign, provenance, planned_departure,
              endurance_minutes, people_on_board, departed_at, closed_at, changed_by, changed_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (flight_id, version) DO NOTHING
            """,
            flight.id(),
            flight.version(),
            flight.status().name(),
            plan.callsign().value(),
            plan.provenance().name(),
            utc(plan.plannedDeparture()),
            plan.enduranceMinutes(),
            plan.peopleOnBoard(),
            utc(flight.departedAt()),
            utc(flight.closedAt()),
            flight.changedBy(),
            utc(flight.changedAt()));
    if (added == 0) {
      return false;
    }
    List<RouteStop> route = new ArrayList<>(List.of(new RouteStop(plan.departure(), 0)));
    route.addAll(plan.stops());
    List<Object[]> rows = new ArrayList<>();
    for (RouteStop stop : route) {
      Place place = stop.place();
      rows.add(
          new Object[] {
            flight.id(),
            flight.version(),
            rows.size(),
            place.kind().name(),
            place.name(),
            place.position().latitudeDegrees(),
            place.position().longitudeDegrees(),
            stop.minutesFromDeparture()
          });
    }
    jdbcTemplate.batchUpdate(
        """
        INSERT INTO offshore_flight_stop (
          flight_id, version, stop, kind, name, latitude, longitude, minutes_from_departure
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
        """,
        rows);
    return true;
  }

  @Override
  public Optional<OffshoreFlight> findNewest(UUID id) {
    return query(
            "SELECT "
                + COLUMNS
                + """
                FROM (
                  SELECT * FROM offshore_flight WHERE flight_id = ? ORDER BY version DESC LIMIT 1
                ) f
                JOIN offshore_flight_stop s USING (flight_id, version)
                ORDER BY s.stop
                """,
            id)
        .stream()
        .findFirst();
  }

  @Override
  public List<OffshoreFlight> findOpenOrClosedAfter(Instant time) {
    return query(
        "SELECT "
            + COLUMNS
            + """
            FROM (
              SELECT DISTINCT ON (flight_id) * FROM offshore_flight
              ORDER BY flight_id, version DESC
            ) f
            JOIN offshore_flight_stop s USING (flight_id, version)
            WHERE f.closed_at IS NULL OR f.closed_at > ?
            ORDER BY f.flight_id, s.stop
            """,
        utc(time));
  }

  /** The rows of one flight follow each other, in the order of the route. */
  private List<OffshoreFlight> query(String sql, Object argument) {
    return jdbcTemplate.query(
        sql,
        rs -> {
          List<OffshoreFlight> flights = new ArrayList<>();
          boolean more = rs.next();
          while (more) {
            Head head = Head.of(rs);
            List<RouteStop> route = new ArrayList<>();
            do {
              route.add(stop(rs));
              more = rs.next();
            } while (more && rs.getObject("flight_id", UUID.class).equals(head.id));
            flights.add(head.withRoute(route));
          }
          return flights;
        },
        argument);
  }

  private record Head(
      UUID id,
      int version,
      Status status,
      Callsign callsign,
      DataProvenance provenance,
      Instant plannedDeparture,
      Integer enduranceMinutes,
      Integer peopleOnBoard,
      Instant departedAt,
      Instant closedAt,
      String changedBy,
      Instant changedAt) {

    static Head of(ResultSet rs) throws SQLException {
      return new Head(
          rs.getObject("flight_id", UUID.class),
          rs.getInt("version"),
          Status.valueOf(rs.getString("status")),
          Callsign.of(rs.getString("callsign")),
          DataProvenance.valueOf(rs.getString("provenance")),
          instant(rs, "planned_departure"),
          rs.getObject("endurance_minutes", Integer.class),
          rs.getObject("people_on_board", Integer.class),
          instant(rs, "departed_at"),
          instant(rs, "closed_at"),
          rs.getString("changed_by"),
          instant(rs, "changed_at"));
    }

    OffshoreFlight withRoute(List<RouteStop> route) {
      return new OffshoreFlight(
          id,
          version,
          status,
          new FlightPlan(
              callsign,
              provenance,
              plannedDeparture,
              route.getFirst().place(),
              route.subList(1, route.size()),
              enduranceMinutes,
              peopleOnBoard),
          departedAt,
          closedAt,
          changedBy,
          changedAt);
    }
  }

  private static RouteStop stop(ResultSet rs) throws SQLException {
    return new RouteStop(
        new Place(
            Place.Kind.valueOf(rs.getString("kind")),
            rs.getString("name"),
            Wgs84Position.of(rs.getDouble("latitude"), rs.getDouble("longitude"))),
        rs.getInt("minutes_from_departure"));
  }

  private static OffsetDateTime utc(Instant instant) {
    return instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  private static Instant instant(ResultSet rs, String column) throws SQLException {
    OffsetDateTime time = rs.getObject(column, OffsetDateTime.class);
    return time == null ? null : time.toInstant();
  }
}
