package dk.helitrack.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dk.helitrack.application.offshore.OffshoreFlightLog;
import dk.helitrack.domain.model.Callsign;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.offshore.FlightPlan;
import dk.helitrack.domain.offshore.OffshoreFlight;
import dk.helitrack.domain.offshore.Place;
import dk.helitrack.domain.offshore.RouteStop;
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
            "TRUNCATE offshore_flight, offshore_flight_stop",
            "UPDATE offshore_flight_stop SET name = 'changed'",
            "DELETE FROM offshore_flight_stop")) {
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
            "minutes_from_departure");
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
          'op-7', now(), %s)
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
        people);
  }
}
