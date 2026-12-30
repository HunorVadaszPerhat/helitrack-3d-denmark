package dk.helitrack.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import dk.helitrack.adapter.in.web.ObstacleController;
import dk.helitrack.application.obstacle.ObstacleCatalogService;
import dk.helitrack.application.obstacle.ObstacleRepository;
import dk.helitrack.domain.obstacle.TurbineImportReport;
import dk.helitrack.domain.obstacle.WindTurbine;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * PostGIS Testcontainers integration test for Sub-Task 2.6.1 (DEA offshore turbine register import,
 * EPSG:25832 spatial persistence, and source/date attribution {@code HT-OBS-02}).
 */
@Testcontainers
@SpringBootTest(properties = {"spring.config.import="})
class PostGisObstacleRepositoryTest {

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

  @Autowired private ObstacleCatalogService catalogService;
  @Autowired private ObstacleRepository obstacleRepository;
  @Autowired private ObstacleController obstacleController;
  @Autowired private JdbcTemplate jdbcTemplate;

  @Test
  @Tag("HT-OBS-02")
  @DisplayName(
      "2.6.1: imports sample DEA register into PostGIS with exact row accounting and source/date")
  void importsSampleDeaRegisterIntoPostGisWithExactRowAccounting() {
    TurbineImportReport report = catalogService.importSampleRegister();

    // Sample file has 13 data rows: 9 valid turbines + 4 rejected rows.
    assertThat(report.totalRows()).isEqualTo(13);
    assertThat(report.loaded()).hasSize(9);
    assertThat(report.rejected()).hasSize(4);
    assertThat(report.loaded().size() + report.rejected().size()).isEqualTo(report.totalRows());
    assertThat(report.rejected()).allSatisfy(r -> assertThat(r.reason()).isNotBlank());

    assertThat(obstacleRepository.count()).isEqualTo(9);

    // Thor turbine with 0.1 m foundation sentinel is stored as NULL, never coerced to 0.0.
    WindTurbine thorMissingFoundation =
        obstacleRepository.findByGsrnId("570715000000005002").orElseThrow();
    assertThat(thorMissingFoundation.windFarmName()).isEqualTo("Thor");
    assertThat(thorMissingFoundation.foundationTopMetres()).isNull();

    // Cross-check Java EPSG:25832 -> WGS-84 projection against PostGIS ST_Transform (< 0.05 m).
    Double maxErrorMetres =
        jdbcTemplate.queryForObject(
            """
            SELECT MAX(
              ST_Distance(
                location_wgs84::geography,
                ST_Transform(location_utm32, 4326)::geography
              )
            )
            FROM wind_turbine_obstacle
            """,
            Double.class);
    assertThat(maxErrorMetres).isNotNull().isCloseTo(0.0, within(0.05));

    // Verify REST API exposes source attribution and register date (HT-OBS-02).
    ResponseEntity<ObstacleController.TurbineCatalogResponse> response =
        obstacleController.listOffshoreTurbines();
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(response.getBody()).isNotNull();
    assertThat(response.getBody().source()).contains("Danish Energy Agency");
    assertThat(response.getBody().registerDate()).isEqualTo("2026-05-15");
    assertThat(response.getBody().count()).isEqualTo(9);

    // Verify 2.6.2 geometry endpoint flags the 1 Thor turbine with missing foundation height.
    ResponseEntity<ObstacleController.TurbineGeometryResponse> geomResponse =
        obstacleController.listOffshoreGeometry();
    assertThat(geomResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(geomResponse.getBody()).isNotNull();
    assertThat(geomResponse.getBody().count()).isEqualTo(9);
    assertThat(geomResponse.getBody().missingFoundationCount()).isEqualTo(1);
  }
}
