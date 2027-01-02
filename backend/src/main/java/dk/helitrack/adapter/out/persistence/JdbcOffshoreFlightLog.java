package dk.helitrack.adapter.out.persistence;

import dk.helitrack.application.offshore.OffshoreFlightLog;
import dk.helitrack.application.offshore.PhaseAcknowledged;
import dk.helitrack.application.offshore.PhaseStart;
import dk.helitrack.application.offshore.ShiftLog.Logged;
import dk.helitrack.domain.model.Callsign;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.offshore.FlightPlan;
import dk.helitrack.domain.offshore.FlightReport;
import dk.helitrack.domain.offshore.OffshoreFlight;
import dk.helitrack.domain.offshore.OffshoreFlight.Status;
import dk.helitrack.domain.offshore.Place;
import dk.helitrack.domain.offshore.Progress;
import dk.helitrack.domain.offshore.RouteStop;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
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
      f.changed_at, f.cruise_knots, f.report, f.last_report_at, f.took_off_at, f.on_deck,
      f.radar_service, f.delay_seconds, f.no_contact_since, f.recorded_at, s.stop, s.kind, s.name, s.latitude, s.longitude,
      s.minutes_from_departure, s.reached_at
      """;

  private final JdbcTemplate jdbcTemplate;

  public JdbcOffshoreFlightLog(JdbcTemplate jdbcTemplate) {
    this.jdbcTemplate = jdbcTemplate;
  }

  @Override
  @Transactional
  public boolean append(OffshoreFlight flight) {
    FlightPlan plan = flight.plan();
    Progress progress = flight.progress();
    int added =
        jdbcTemplate.update(
            """
            INSERT INTO offshore_flight (
              flight_id, version, status, callsign, provenance, planned_departure,
              endurance_minutes, people_on_board, departed_at, closed_at, changed_by, changed_at,
              cruise_knots, report, last_report_at, took_off_at, on_deck, radar_service,
              delay_seconds, no_contact_since
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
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
            utc(flight.changedAt()),
            plan.cruiseKnots(),
            flight.report() == null ? null : flight.report().name(),
            progress == null ? null : utc(progress.lastReportAt()),
            progress == null ? null : utc(progress.tookOffAt()),
            progress != null && progress.onDeck(),
            progress != null && progress.radarService(),
            progress == null ? 0 : progress.delay().toSeconds(),
            progress == null ? null : utc(progress.noContactSince()));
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
            stop.minutesFromDeparture(),
            progress == null ? null : utc(progress.reachedAt().get(rows.size()))
          });
    }
    jdbcTemplate.batchUpdate(
        """
        INSERT INTO offshore_flight_stop (
          flight_id, version, stop, kind, name, latitude, longitude, minutes_from_departure,
          reached_at
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
        """,
        rows);
    return true;
  }

  @Override
  public void recordPhase(PhaseStart phase) {
    jdbcTemplate.update(
        """
        INSERT INTO offshore_phase (
          flight_id, phase, started_at, cause, expected_at, version, noticed_at,
          last_latitude, last_longitude, last_seen_at
        ) VALUES (?, ?, ?, ?, ?, ?, ?,
          (SELECT latitude FROM offshore_seen_position WHERE flight_id = ?),
          (SELECT longitude FROM offshore_seen_position WHERE flight_id = ?),
          (SELECT seen_at FROM offshore_seen_position WHERE flight_id = ?))
        ON CONFLICT (flight_id, phase, started_at) DO NOTHING
        """,
        phase.flightId(),
        phase.start().phase().name(),
        utc(phase.start().since()),
        phase.start().cause().name(),
        utc(phase.expectedAt()),
        phase.version(),
        utc(phase.noticedAt()),
        phase.flightId(),
        phase.flightId(),
        phase.flightId());
  }

  @Override
  public void recordAcknowledged(PhaseAcknowledged acknowledged) {
    jdbcTemplate.update(
        """
        INSERT INTO offshore_phase_acknowledged (
          flight_id, phase, started_at, acknowledged_by, acknowledged_at
        ) VALUES (?, ?, ?, ?, ?)
        ON CONFLICT DO NOTHING
        """,
        acknowledged.flightId(),
        acknowledged.phase().name(),
        utc(acknowledged.since()),
        acknowledged.by(),
        utc(acknowledged.at()));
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

  private List<OffshoreFlight> query(String sql, Object argument) {
    return read(jdbcTemplate, sql, argument).stream().map(Logged::entry).toList();
  }

  /** Every version of these flights that was recorded up to a time, in order. */
  static List<Logged<OffshoreFlight>> versions(JdbcTemplate jdbcTemplate, UUID[] ids, Instant until) {
    return read(
        jdbcTemplate,
        "SELECT "
            + COLUMNS
            + """
            FROM offshore_flight f
            JOIN offshore_flight_stop s USING (flight_id, version)
            WHERE f.flight_id = ANY (?) AND f.recorded_at <= ?
            ORDER BY f.flight_id, f.version, s.stop
            """,
        ids,
        utc(until));
  }

  /** The rows of one version follow each other, in the order of the route. */
  private static List<Logged<OffshoreFlight>> read(
      JdbcTemplate jdbcTemplate, String sql, Object... arguments) {
    return jdbcTemplate.query(
        sql,
        rs -> {
          List<Logged<OffshoreFlight>> flights = new ArrayList<>();
          boolean more = rs.next();
          while (more) {
            Head head = Head.of(rs);
            Instant recordedAt = instant(rs, "recorded_at");
            List<RouteStop> route = new ArrayList<>();
            SortedMap<Integer, Instant> reached = new TreeMap<>();
            do {
              route.add(stop(rs));
              Instant reachedAt = instant(rs, "reached_at");
              if (reachedAt != null) {
                reached.put(rs.getInt("stop"), reachedAt);
              }
              more = rs.next();
            } while (more
                && rs.getInt("version") == head.version
                && rs.getObject("flight_id", UUID.class).equals(head.id));
            flights.add(new Logged<>(head.with(route, reached), recordedAt));
          }
          return flights;
        },
        arguments);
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
      Instant changedAt,
      Integer cruiseKnots,
      FlightReport.Kind report,
      Instant lastReportAt,
      Instant tookOffAt,
      Instant noContactSince,
      boolean onDeck,
      boolean radarService,
      Duration delay) {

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
          instant(rs, "changed_at"),
          rs.getObject("cruise_knots", Integer.class),
          rs.getString("report") == null
              ? null
              : FlightReport.Kind.valueOf(rs.getString("report")),
          instant(rs, "last_report_at"),
          instant(rs, "took_off_at"),
          instant(rs, "no_contact_since"),
          rs.getBoolean("on_deck"),
          rs.getBoolean("radar_service"),
          Duration.ofSeconds(rs.getInt("delay_seconds")));
    }

    OffshoreFlight with(List<RouteStop> route, SortedMap<Integer, Instant> reached) {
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
              peopleOnBoard,
              cruiseKnots),
          departedAt,
          closedAt,
          // Flights from before V9 have no times of their own.
          departedAt == null
              ? null
              : new Progress(
                  reached,
                  tookOffAt == null ? departedAt : tookOffAt,
                  lastReportAt == null ? departedAt : lastReportAt,
                  noContactSince,
                  onDeck,
                  radarService,
                  delay),
          report,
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

  static OffsetDateTime utc(Instant instant) {
    return instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  static Instant instant(ResultSet rs, String column) throws SQLException {
    OffsetDateTime time = rs.getObject(column, OffsetDateTime.class);
    return time == null ? null : time.toInstant();
  }
}
