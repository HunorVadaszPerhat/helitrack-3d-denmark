package dk.helitrack.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dk.helitrack.application.offshore.OffshoreFlightLog;
import dk.helitrack.application.offshore.PhaseStart;
import dk.helitrack.application.offshore.SearchLog;
import dk.helitrack.application.offshore.SeenPosition;
import dk.helitrack.domain.model.Callsign;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.offshore.AlertingPhase;
import dk.helitrack.domain.offshore.AlertingRules;
import dk.helitrack.domain.offshore.FlightPlan;
import dk.helitrack.domain.offshore.FlightReport;
import dk.helitrack.domain.offshore.FlightReport.Kind;
import dk.helitrack.domain.offshore.OffshoreFlight;
import dk.helitrack.domain.offshore.Place;
import dk.helitrack.domain.offshore.RouteStop;
import dk.helitrack.domain.offshore.SearchConditions;
import dk.helitrack.domain.offshore.SearchObject;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/** The record of offshore flights in a real database (Sub-Task 3.5.1). */
@Testcontainers
@SpringBootTest(
    properties = {"spring.config.import=", "helitrack.simulator.feeder.enabled=false"})
class JdbcOffshoreFlightLogTest {

  private static final DockerImageName POSTGIS_IMAGE =
      DockerImageName.parse("postgis/postgis:17-3.7").asCompatibleSubstituteFor("postgres");
  private static final Instant NOW = Instant.parse("2027-01-02T10:00:00.123456Z");

  @Container
  static final PostgreSQLContainer POSTGRES =
      new PostgreSQLContainer(POSTGIS_IMAGE)
          .withDatabaseName("helitrack")
          .withUsername("helitrack_owner")
          .withPassword("testcontainers-ephemeral-only");

  @DynamicPropertySource
  static void registerDataSourceProperties(DynamicPropertyRegistry registry) {
    registry.add(
        "spring.datasource.url",
        () -> POSTGRES.getJdbcUrl() + "&currentSchema=helitrack,public");
    registry.add("spring.datasource.username", POSTGRES::getUsername);
    registry.add("spring.datasource.password", POSTGRES::getPassword);
    registry.add("spring.flyway.user", POSTGRES::getUsername);
    registry.add("spring.flyway.password", POSTGRES::getPassword);
    registry.add("spring.flyway.create-schemas", () -> "true");
  }

  @Autowired private OffshoreFlightLog flights;
  @Autowired private SearchLog searches;
  @Autowired private JdbcTemplate jdbcTemplate;

  @Test
  @DisplayName("3.5.1: flights come back as stored, newest version only, closed ones for a while")
  void newestVersions() {
    OffshoreFlight planned = OffshoreFlight.file(plan(null, null), "op-æøå", NOW);
    OffshoreFlight complete = planned.revise(plan(200, 12), "op-7", NOW);
    OffshoreFlight active = complete.depart(NOW, "op-7", NOW);
    for (OffshoreFlight version : List.of(planned, complete, active)) {
      assertThat(flights.append(version)).isTrue();
      assertThat(flights.findNewest(version.id())).contains(version);
    }
    OffshoreFlight other = OffshoreFlight.file(plan(null, 3), "op-7", NOW);
    flights.append(other);
    OffshoreFlight cancelled = other.cancel("op-7", NOW);
    flights.append(cancelled);

    assertThat(flights.findOpenOrClosedAfter(NOW.minusSeconds(1)))
        .contains(active, cancelled)
        .doesNotContain(planned, complete, other);
    assertThat(flights.findOpenOrClosedAfter(NOW.plus(Duration.ofDays(365))))
        .contains(active)
        .doesNotContain(cancelled);
    assertThat(flights.findNewest(UUID.randomUUID())).isEmpty();
  }

  @Test
  @DisplayName("3.5.2: after a restart, the progress is as it was")
  void progress() {
    Instant later = NOW.plusSeconds(10_000);
    OffshoreFlight flight = OffshoreFlight.file(plan(200, 12), "op-7", NOW);
    flights.append(flight);
    flight = flight.depart(NOW, "op-7", NOW);
    flights.append(flight);
    for (FlightReport report :
        List.of(
            new FlightReport(Kind.RADAR_SERVICE_ON, NOW.plusSeconds(60), null, null),
            new FlightReport(Kind.RADAR_SERVICE_OFF, NOW.plusSeconds(600), null, null),
            new FlightReport(
                Kind.OPERATIONS_NORMAL, NOW.plusSeconds(1_500), null, NOW.plusSeconds(1_700)),
            new FlightReport(Kind.POSITION, NOW.plusSeconds(1_860), 1, null),
            new FlightReport(Kind.NO_CONTACT, NOW.plusSeconds(1_900), null, null),
            new FlightReport(Kind.CONFIRMED_SAFE, NOW.plusSeconds(1_950), null, null),
            new FlightReport(Kind.LANDING, NOW.plusSeconds(3_900), 2, null),
            new FlightReport(
                Kind.TAKE_OFF, NOW.plusSeconds(4_800), null, NOW.plusSeconds(8_700)))) {
      flight = flight.report(report, "op-7", later);
      flights.append(flight);
      assertThat(flights.findNewest(flight.id())).as("%s", report).contains(flight);
    }
  }

  @Test
  @DisplayName("HT-OFF-02: a phase that is found again after a restart is recorded only once")
  void phases() {
    OffshoreFlight flight = OffshoreFlight.file(plan(200, 12), "op-7", NOW);
    flights.append(flight);
    for (Instant noticed : List.of(NOW.plusSeconds(600), NOW.plusSeconds(900))) {
      for (AlertingPhase phase : AlertingPhase.values()) {
        for (AlertingRules.Cause cause : AlertingRules.Cause.values()) {
          AlertingRules.Start start =
              new AlertingRules.Start(phase, cause, NOW.plusSeconds(cause.ordinal()));
          flights.recordPhase(new PhaseStart(flight.id(), 1, start, NOW, noticed));
        }
      }
    }
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT DISTINCT noticed_at - expected_at = INTERVAL '600 s' FROM offshore_phase"
                    + " WHERE flight_id = ? GROUP BY noticed_at, expected_at HAVING count(*) = 9",
                Boolean.class,
                flight.id()))
        .containsExactly(true);
  }

  @Test
  @DisplayName("3.5.4: the last position is the newest one, also if an older one comes later")
  void seenPosition() {
    UUID id = UUID.randomUUID();
    assertThat(searches.findSeen(id)).isEmpty();
    SeenPosition first = new SeenPosition(Wgs84Position.of(56, 7), NOW, "458801", null);
    SeenPosition newer =
        new SeenPosition(Wgs84Position.of(56.1, 7.1), NOW.plusSeconds(1), "458801", 130.5);
    for (SeenPosition each : List.of(first, newer, first)) {
      searches.saveSeen(id, each);
    }
    assertThat(searches.findSeen(id)).contains(newer);
  }

  @Test
  @DisplayName("3.5.4: what was entered for a search comes back as stored, the newest entry only")
  void searchConditions() {
    UUID id = UUID.randomUUID();
    assertThat(searches.findNewestConditions(id)).isEmpty();
    SearchConditions empty =
        new SearchConditions(1, SearchObject.LIFE_RAFT, null, null, null, "op-æøå", NOW);
    SearchConditions full =
        new SearchConditions(
            2,
            SearchObject.PERSON_IN_WATER,
            new SearchConditions.Wind(0, 0),
            new SearchConditions.Current(0, 0),
            new SearchConditions.Position(Wgs84Position.of(56, 7), NOW, 0),
            "op-7",
            NOW);
    for (SearchConditions each : List.of(empty, full)) {
      assertThat(searches.append(id, each)).isTrue();
      assertThat(searches.append(id, each)).isFalse();
      assertThat(searches.findNewestConditions(id)).contains(each);
    }
  }

  @Test
  @DisplayName("3.5.2: a flight that was active before the migration can be followed")
  void flightFromBeforeTheMigration() {
    insertActive("200, 12");
    UUID id =
        jdbcTemplate.queryForObject(
            "SELECT flight_id FROM offshore_flight WHERE changed_by = 'op-old' LIMIT 1", UUID.class);
    jdbcTemplate.update(
        """
        INSERT INTO offshore_flight_stop (
          flight_id, version, stop, kind, name, latitude, longitude, minutes_from_departure
        ) VALUES (?, 1, 0, 'AERODROME', 'EKEB', 55.5259, 8.5534, 0),
                 (?, 1, 1, 'HELIDECK', 'Deck-A', 55.7, 4.8, 64)
        """,
        id,
        id);
    OffshoreFlight flight = flights.findNewest(id).orElseThrow();
    assertThat(flight.progress().lastReportAt()).isEqualTo(flight.departedAt());
    assertThat(flight.progress().reached()).isZero();
  }

  @Test
  @DisplayName("Of two operators, only the first one makes the next version")
  void sameVersionTwice() {
    OffshoreFlight planned = OffshoreFlight.file(plan(200, 12), "op-7", NOW);
    OffshoreFlight first = planned.revise(plan(200, 14), "op-7", NOW);
    flights.append(planned);
    assertThat(flights.append(first)).isTrue();
    assertThat(flights.append(planned.cancel("op-8", NOW))).isFalse();
    assertThat(flights.findNewest(planned.id())).contains(first);
  }

  @Test
  @DisplayName("3.5.1: the database itself refuses an active flight without endurance or number")
  void databaseRefusesIncompleteFlight() {
    for (String missing : List.of("NULL, 12", "200, NULL", "NULL, NULL")) {
      assertThatThrownBy(() -> insertActive(missing))
          .as(missing)
          .hasMessageContaining("chk_offshore_flight_complete");
    }
    assertThat(insertActive("200, 12")).isEqualTo(1);
  }

  @Test
  void recordIsPermanent() {
    OffshoreFlight flight = OffshoreFlight.file(plan(200, 12), "op-7", NOW);
    flights.append(flight);
    for (String edit :
        List.of(
            "UPDATE offshore_flight SET people_on_board = 1",
            "DELETE FROM offshore_flight",
            "TRUNCATE offshore_flight, offshore_flight_stop, offshore_phase,"
                + " offshore_phase_acknowledged",
            "UPDATE offshore_flight_stop SET name = 'changed'",
            "DELETE FROM offshore_flight_stop",
            "UPDATE offshore_phase SET started_at = now()",
            "TRUNCATE offshore_phase, offshore_phase_acknowledged",
            "UPDATE offshore_phase_acknowledged SET acknowledged_by = 'x'",
            "UPDATE offshore_note SET note = 'changed'",
            "DELETE FROM offshore_note",
            "UPDATE offshore_handover SET remarks = 'changed'",
            "DELETE FROM offshore_handover",
            "UPDATE offshore_handover_position SET latitude = 0",
            "DELETE FROM offshore_handover_position",
            "UPDATE offshore_search SET entry = 7",
            "DELETE FROM offshore_search")) {
      assertThatThrownBy(() -> jdbcTemplate.execute(edit))
          .as(edit)
          .hasMessageContaining("append-only");
    }
    assertThat(flights.findNewest(flight.id())).contains(flight);
  }

  @Test
  @DisplayName("HT-OFF-03: a new column needs a decision here. Is it a name of a person?")
  void onlyTheseColumnsExist() {
    assertThat(columns("offshore_flight"))
        .containsExactlyInAnyOrder(
            "flight_id",
            "version",
            "status",
            "callsign",
            "provenance",
            "planned_departure",
            "endurance_minutes",
            "people_on_board",
            "departed_at",
            "closed_at",
            "changed_by", // the operator, not somebody on board
            "changed_at",
            "recorded_at",
            "cruise_knots",
            "report",
            "last_report_at",
            "took_off_at",
            "on_deck",
            "radar_service",
            "delay_seconds",
            "no_contact_since");
    assertThat(columns("offshore_phase"))
        .containsExactlyInAnyOrder(
            "flight_id",
            "phase",
            "started_at",
            "cause",
            "expected_at",
            "version",
            "noticed_at",
            "recorded_at",
            "last_latitude",
            "last_longitude",
            "last_seen_at");
    assertThat(columns("offshore_phase_acknowledged"))
        .containsExactlyInAnyOrder(
            "flight_id",
            "phase",
            "started_at",
            "acknowledged_by", // the operator
            "acknowledged_at",
            "recorded_at");
    assertThat(columns("offshore_note"))
        .containsExactlyInAnyOrder(
            "note_id",
            "flight_id",
            "note", // the page says that names of passengers must not be in it
            "written_by", // the operator
            "written_at",
            "recorded_at");
    assertThat(columns("offshore_handover"))
        .containsExactlyInAnyOrder(
            "number",
            "log_from",
            "log_until",
            "handed_over_by", // the operators
            "taken_over_by",
            "remarks"); // as for the note
    assertThat(columns("offshore_handover_position"))
        .containsExactlyInAnyOrder("number", "flight_id", "latitude", "longitude", "seen_at");
    assertThat(columns("offshore_seen_position"))
        .containsExactlyInAnyOrder(
            "flight_id", "latitude", "longitude", "seen_at", "icao24", "ground_speed_knots");
    assertThat(columns("offshore_search"))
        .containsExactlyInAnyOrder(
            "flight_id",
            "entry",
            "search_object",
            "wind_from_degrees",
            "wind_knots",
            "current_towards_degrees",
            "current_knots",
            "latitude",
            "longitude",
            "position_at",
            "position_error_nm",
            "entered_by", // the operator, not somebody on board
            "entered_at",
            "recorded_at");
    assertThat(columns("offshore_flight_stop"))
        .containsExactlyInAnyOrder(
            "flight_id",
            "version",
            "stop",
            "kind",
            "name", // of the place
            "latitude",
            "longitude",
            "minutes_from_departure",
            "reached_at");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT data_type FROM information_schema.columns"
                    + " WHERE table_name = 'offshore_flight' AND column_name = 'people_on_board'",
                String.class))
        .isEqualTo("integer");
  }

  private int insertActive(String enduranceAndPeople) {
    return jdbcTemplate.update(
        """
        INSERT INTO offshore_flight (
          flight_id, version, status, callsign, provenance, planned_departure, departed_at,
          changed_by, changed_at, endurance_minutes, people_on_board
        ) VALUES (gen_random_uuid(), 1, 'ACTIVE', 'SIMSHU1', 'SIMULATED', now(), now(),
          'op-old', now(), %s)
        """
            .formatted(enduranceAndPeople));
  }

  private List<String> columns(String table) {
    return jdbcTemplate.queryForList(
        "SELECT column_name FROM information_schema.columns WHERE table_name = ?",
        String.class,
        table);
  }

  private static FlightPlan plan(Integer endurance, Integer people) {
    return new FlightPlan(
        Callsign.of("SIMSHU1"),
        DataProvenance.SIMULATED,
        NOW.plusSeconds(1_800),
        new Place(Place.Kind.AERODROME, "EKEB", Wgs84Position.of(55.5259, 8.5534)),
        List.of(
            new RouteStop(
                new Place(Place.Kind.POINT, "Øst 1", Wgs84Position.of(55.6, 6.7)), 32),
            new RouteStop(
                new Place(Place.Kind.HELIDECK, "Deck-A", Wgs84Position.of(55.7, 4.8)), 64),
            new RouteStop(
                new Place(Place.Kind.AERODROME, "EKEB", Wgs84Position.of(55.5259, 8.5534)), 140)),
        endurance,
        people,
        125);
  }
}
