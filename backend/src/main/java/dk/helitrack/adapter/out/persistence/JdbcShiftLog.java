package dk.helitrack.adapter.out.persistence;

import static dk.helitrack.adapter.out.persistence.JdbcOffshoreFlightLog.instant;
import static dk.helitrack.adapter.out.persistence.JdbcOffshoreFlightLog.utc;

import dk.helitrack.application.offshore.PhaseAcknowledged;
import dk.helitrack.application.offshore.PhaseStart;
import dk.helitrack.application.offshore.ShiftLog;
import dk.helitrack.application.offshore.ShiftLogService;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.offshore.AlertingPhase;
import dk.helitrack.domain.offshore.AlertingRules;
import dk.helitrack.domain.offshore.Handover;
import dk.helitrack.domain.offshore.ShiftNote;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** All append-only tables of the offshore flights, read as one log (Sub-Task 3.5.6). */
@Repository
public class JdbcShiftLog implements ShiftLog {

  /** Flights that were open at the end, and those that something was recorded about. */
  private static final String FLIGHTS_OF_PERIOD =
      """
      SELECT flight_id FROM (
        SELECT DISTINCT ON (flight_id) flight_id, closed_at FROM offshore_flight
        WHERE recorded_at <= ? ORDER BY flight_id, version DESC
      ) newest WHERE closed_at IS NULL
      UNION SELECT flight_id FROM offshore_flight WHERE recorded_at > ? AND recorded_at <= ?
      UNION SELECT flight_id FROM offshore_phase WHERE recorded_at > ? AND recorded_at <= ?
      UNION SELECT flight_id FROM offshore_phase_acknowledged
        WHERE recorded_at > ? AND recorded_at <= ?
      UNION SELECT flight_id FROM offshore_search WHERE recorded_at > ? AND recorded_at <= ?
      UNION SELECT flight_id FROM offshore_note
        WHERE recorded_at > ? AND recorded_at <= ? AND flight_id IS NOT NULL
      """;

  private final JdbcTemplate jdbcTemplate;

  public JdbcShiftLog(JdbcTemplate jdbcTemplate) {
    this.jdbcTemplate = jdbcTemplate;
  }

  @Override
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Records read(Instant from, Instant until, Integer handover) {
    OffsetDateTime after = utc(from);
    OffsetDateTime end = utc(until);
    UUID[] ids =
        jdbcTemplate
            .queryForList(
                FLIGHTS_OF_PERIOD,
                UUID.class,
                end, after, end, after, end, after, end, after, end, after, end)
            .toArray(UUID[]::new);
    return new Records(
        JdbcOffshoreFlightLog.versions(jdbcTemplate, ids, until),
        ofFlights(
            "offshore_phase",
            // The less serious one first, if both were noticed together
            "noticed_at, array_position(ARRAY['UNCERTAINTY', 'ALERT', 'DISTRESS'], phase::text)",
            JdbcShiftLog::phase,
            ids,
            end),
        ofFlights(
            "offshore_phase_acknowledged", "acknowledged_at", JdbcShiftLog::acknowledged, ids, end),
        ofFlights(
            "offshore_search",
            "flight_id, entry",
            rs ->
                new LoggedSearch(
                    rs.getObject("flight_id", UUID.class), JdbcSearchLog.conditions(rs)),
            ids,
            end),
        jdbcTemplate.query(
            "SELECT * FROM offshore_note WHERE recorded_at > ? AND recorded_at <= ?"
                + " ORDER BY note_id",
            logged(JdbcShiftLog::note),
            after,
            end),
        handover == null ? Map.of() : positions(handover));
  }

  private interface Reader<T> {
    T read(ResultSet rs) throws SQLException;
  }

  private static <T> RowMapper<Logged<T>> logged(Reader<T> reader) {
    return (rs, row) -> new Logged<>(reader.read(rs), instant(rs, "recorded_at"));
  }

  private <T> List<Logged<T>> ofFlights(
      String table, String order, Reader<T> reader, UUID[] ids, OffsetDateTime until) {
    return jdbcTemplate.query(
        "SELECT * FROM "
            + table
            + " WHERE flight_id = ANY (?) AND recorded_at <= ? ORDER BY "
            + order,
        logged(reader),
        ids,
        until);
  }

  private static LoggedPhase phase(ResultSet rs) throws SQLException {
    Instant seenAt = instant(rs, "last_seen_at");
    return new LoggedPhase(
        new PhaseStart(
            rs.getObject("flight_id", UUID.class),
            rs.getInt("version"),
            new AlertingRules.Start(
                AlertingPhase.valueOf(rs.getString("phase")),
                AlertingRules.Cause.valueOf(rs.getString("cause")),
                instant(rs, "started_at")),
            instant(rs, "expected_at"),
            instant(rs, "noticed_at")),
        seenAt == null
            ? null
            : new LastSeen(
                Wgs84Position.of(rs.getDouble("last_latitude"), rs.getDouble("last_longitude")),
                seenAt));
  }

  private static PhaseAcknowledged acknowledged(ResultSet rs) throws SQLException {
    return new PhaseAcknowledged(
        rs.getObject("flight_id", UUID.class),
        AlertingPhase.valueOf(rs.getString("phase")),
        instant(rs, "started_at"),
        rs.getString("acknowledged_by"),
        instant(rs, "acknowledged_at"));
  }

  private static ShiftNote note(ResultSet rs) throws SQLException {
    return new ShiftNote(
        rs.getObject("flight_id", UUID.class),
        rs.getString("note"),
        rs.getString("written_by"),
        instant(rs, "written_at"));
  }

  private Map<UUID, LastSeen> positions(int handover) {
    Map<UUID, LastSeen> positions = new HashMap<>();
    jdbcTemplate.query(
        "SELECT * FROM offshore_handover_position WHERE number = ?",
        rs -> {
          positions.put(
              rs.getObject("flight_id", UUID.class),
              new LastSeen(
                  Wgs84Position.of(rs.getDouble("latitude"), rs.getDouble("longitude")),
                  instant(rs, "seen_at")));
        },
        handover);
    return positions;
  }

  @Override
  public void append(ShiftNote note) {
    jdbcTemplate.update(
        "INSERT INTO offshore_note (flight_id, note, written_by, written_at) VALUES (?, ?, ?, ?)",
        note.flightId(),
        note.text(),
        note.writtenBy(),
        utc(note.writtenAt()));
  }

  @Override
  @Transactional
  public Optional<Handover> handOver(int number, String by, String to, String remarks) {
    // Waits for those who are writing, and lets nobody else write until this is stored. Without it,
    // a row could get a time before the cut and appear after the report was made.
    jdbcTemplate.execute("SET LOCAL lock_timeout = '2s'");
    jdbcTemplate.execute(
        "LOCK TABLE offshore_flight, offshore_phase, offshore_phase_acknowledged, offshore_search,"
            + " offshore_note, offshore_handover IN SHARE ROW EXCLUSIVE MODE");
    Optional<Handover> last = newestHandovers(1).stream().findFirst();
    if (number != last.map(Handover::number).orElse(0) + 1) {
      return Optional.empty();
    }
    Instant until =
        jdbcTemplate
            .queryForObject("SELECT clock_timestamp()", OffsetDateTime.class)
            .toInstant();
    Instant from = last.map(Handover::until).orElse(until.minus(ShiftLogService.FIRST_PERIOD));
    Handover handover = new Handover(number, from, until, by, to, remarks);
    jdbcTemplate.update(
        """
        INSERT INTO offshore_handover (
          number, log_from, log_until, handed_over_by, taken_over_by, remarks
        ) VALUES (?, ?, ?, ?, ?, ?)
        """,
        handover.number(),
        utc(handover.from()),
        utc(handover.until()),
        handover.handedOverBy(),
        handover.takenOverBy(),
        handover.remarks());
    jdbcTemplate.update(
        """
        INSERT INTO offshore_handover_position (number, flight_id, latitude, longitude, seen_at)
        SELECT ?, flight_id, seen.latitude, seen.longitude, seen.seen_at
        FROM (
          SELECT DISTINCT ON (flight_id) flight_id, status FROM offshore_flight
          ORDER BY flight_id, version DESC
        ) newest
        JOIN offshore_seen_position seen USING (flight_id)
        WHERE newest.status = 'ACTIVE'
        """,
        number);
    return Optional.of(handover);
  }

  @Override
  public List<Handover> newestHandovers(int limit) {
    return jdbcTemplate.query(
        "SELECT * FROM offshore_handover ORDER BY number DESC LIMIT ?",
        (rs, row) -> handover(rs),
        limit);
  }

  @Override
  public Optional<Handover> findHandover(int number) {
    return jdbcTemplate
        .query(
            "SELECT * FROM offshore_handover WHERE number = ?", (rs, row) -> handover(rs), number)
        .stream()
        .findFirst();
  }

  private static Handover handover(ResultSet rs) throws SQLException {
    return new Handover(
        rs.getInt("number"),
        instant(rs, "log_from"),
        instant(rs, "log_until"),
        rs.getString("handed_over_by"),
        rs.getString("taken_over_by"),
        rs.getString("remarks"));
  }
}
