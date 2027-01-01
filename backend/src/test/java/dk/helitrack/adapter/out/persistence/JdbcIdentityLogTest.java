package dk.helitrack.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dk.helitrack.application.traffic.IdentityLog;
import dk.helitrack.domain.airpicture.Identity;
import dk.helitrack.domain.airpicture.IdentityChange;
import dk.helitrack.domain.airpicture.TrackIdentity;
import dk.helitrack.domain.airpicture.TrackIdentity.SetBy;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.Icao24;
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

/** The record of identity changes in a real database (Sub-Task 3.3.3). */
@Testcontainers
@SpringBootTest(
    properties = {"spring.config.import=", "helitrack.simulator.feeder.enabled=false"})
class JdbcIdentityLogTest {

  private static final DockerImageName POSTGIS_IMAGE =
      DockerImageName.parse("postgis/postgis:17-3.7").asCompatibleSubstituteFor("postgres");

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

  @Autowired private IdentityLog identityLog;
  @Autowired private JdbcTemplate jdbcTemplate;

  @Test
  @DisplayName("3.3.3: changes come back as stored, and nobody can edit or delete them")
  void recordIsPermanent() {
    UUID track = UUID.randomUUID();
    List<IdentityChange> changes =
        List.of(
            change(track, 1, Identity.UNKNOWN, Identity.NEUTRAL, SetBy.RULE, null),
            change(track, 1, Identity.NEUTRAL, Identity.SUSPECT, SetBy.OPERATOR, "op-7"));
    identityLog.append(changes);
    identityLog.append(
        List.of(
            change(UUID.randomUUID(), 2, Identity.UNKNOWN, Identity.FRIEND, SetBy.RULE, null)));

    assertThat(identityLog.findByTrack(track)).isEqualTo(changes);
    for (String edit :
        List.of(
            "UPDATE identity_change SET reason = 'changed'",
            "DELETE FROM identity_change",
            "TRUNCATE identity_change")) {
      assertThatThrownBy(() -> jdbcTemplate.execute(edit))
          .as(edit)
          .hasMessageContaining("append-only");
    }
    assertThat(identityLog.findByTrack(track)).isEqualTo(changes);
  }

  @Test
  @DisplayName("3.3.3: if one change of a batch cannot be stored, none is")
  void batchIsAllOrNothing() {
    UUID track = UUID.randomUUID();
    assertThatThrownBy(
            () ->
                identityLog.append(
                    List.of(
                        change(track, 3, Identity.UNKNOWN, Identity.FRIEND, SetBy.RULE, null),
                        change(track, 70_000, Identity.FRIEND, Identity.NEUTRAL, SetBy.RULE, null))))
        .isInstanceOf(RuntimeException.class);
    assertThat(identityLog.findByTrack(track)).isEmpty();
  }

  private static IdentityChange change(
      UUID track, int number, Identity from, Identity to, SetBy setBy, String operator) {
    return new IdentityChange(
        track,
        number,
        DataProvenance.SIMULATED,
        Icao24.of("458801"),
        from,
        new TrackIdentity(
            to, setBy, "Reason æøå", operator, Instant.parse("2027-01-01T10:00:00.123456Z")));
  }
}
