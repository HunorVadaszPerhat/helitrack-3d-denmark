package dk.helitrack.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.adapter.in.web.AirspaceController;
import dk.helitrack.adapter.out.airspace.AirspaceDatasetLoader;
import dk.helitrack.application.airspace.AirspaceCatalogService;
import dk.helitrack.domain.airspace.AirspaceVolume;
import dk.helitrack.domain.airspace.ValidityWindow;
import dk.helitrack.domain.airspace.VerticalLimit;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * PostGIS Testcontainers integration test for Sub-Task 2.5.2 ({@code HT-AIR-03}):
 * proves that pre-loading the next AIRAC cycle switches cleanly on its effective date while
 * preserving every past version so a query for last month returns the airspace valid then.
 */
@Testcontainers
@SpringBootTest(properties = {"spring.config.import="})
class PostGisAirspaceCycleRepositoryTest {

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

  @Autowired private AirspaceDatasetLoader datasetLoader;
  @Autowired private AirspaceCatalogService catalogService;
  @Autowired private AirspaceController airspaceController;

  @Test
  @Tag("HT-AIR-03")
  @DisplayName(
      "HT-AIR-03: pre-loading next AIRAC cycle switches on effective date and preserves last month")
  void preLoadingNextCycleSwitchesOnEffectiveDateAndPreservesLastMonth() {
    List<AirspaceVolume> baseVolumes = datasetLoader.loadDefaultSyntheticDataset();

    // 1. Load last month's AIRAC cycle (2026-12, effective 2026-11-26): EKCH-CTR-SYN ceiling 1,500 ft AMSL.
    List<AirspaceVolume> cycle202612 =
        withCycleAndCtrCeiling(baseVolumes, "2026-12", LocalDate.of(2026, 11, 26), 1500.0);
    assertThat(catalogService.loadCycle(cycle202612)).isEqualTo(6);

    // 2. Load current AIRAC cycle (2026-13, effective 2026-12-24): EKCH-CTR-SYN ceiling raised to 2,000 ft AMSL.
    List<AirspaceVolume> cycle202613 =
        withCycleAndCtrCeiling(baseVolumes, "2026-13", LocalDate.of(2026, 12, 24), 2000.0);
    assertThat(catalogService.loadCycle(cycle202613)).isEqualTo(6);

    // 3. Pre-load NEXT AIRAC cycle (2027-01, effective 2027-01-21) weeks before its effective date:
    //    EKCH-CTR-SYN ceiling raised to 2,500 ft AMSL.
    List<AirspaceVolume> cycle202701 =
        withCycleAndCtrCeiling(baseVolumes, "2027-01", LocalDate.of(2027, 1, 21), 2500.0);
    assertThat(catalogService.loadCycle(cycle202701)).isEqualTo(6);

    // All three cycles remain stored in chronological order.
    assertThat(catalogService.loadedCycles()).containsExactly("2026-12", "2026-13", "2027-01");

    // Query for LAST MONTH (2026-11-30) returns cycle 2026-12 (1,500 ft AMSL).
    AirspaceVolume lastMonthCtr =
        findCtr(catalogService.volumesValidOn(LocalDate.of(2026, 11, 30)));
    assertThat(lastMonthCtr.validity().airacCycle()).isEqualTo("2026-12");
    assertThat(lastMonthCtr.upperLimit().value()).isEqualTo(1500.0);

    // Query for TODAY (2026-12-30) returns current cycle 2026-13 (2,000 ft AMSL) — NOT pre-loaded 2027-01.
    AirspaceVolume todayCtr =
        findCtr(catalogService.volumesValidAt(Instant.parse("2026-12-30T12:00:00Z")));
    assertThat(todayCtr.validity().airacCycle()).isEqualTo("2026-13");
    assertThat(todayCtr.upperLimit().value()).isEqualTo(2000.0);

    // Query on NEXT cycle's effective date (2027-01-21) switches automatically to 2027-01 (2,500 ft AMSL).
    AirspaceVolume nextCycleCtr =
        findCtr(catalogService.volumesValidOn(LocalDate.of(2027, 1, 21)));
    assertThat(nextCycleCtr.validity().airacCycle()).isEqualTo("2027-01");
    assertThat(nextCycleCtr.upperLimit().value()).isEqualTo(2500.0);

    // Verify REST API returns last month's exact version via /api/v1/airspace/volumes?date=2026-11-30.
    ResponseEntity<AirspaceController.AirspaceVolumesResponse> apiResponse =
        airspaceController.volumes(null, "2026-11-30");
    assertThat(apiResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(apiResponse.getBody()).isNotNull();
    assertThat(findCtr(apiResponse.getBody().volumes()).validity().airacCycle())
        .isEqualTo("2026-12");
  }

  private static List<AirspaceVolume> withCycleAndCtrCeiling(
      List<AirspaceVolume> source, String cycle, LocalDate effectiveFrom, double ctrCeilingAmslFt) {
    ValidityWindow window = new ValidityWindow(cycle, effectiveFrom, null);
    return source.stream()
        .map(
            v ->
                new AirspaceVolume(
                    v.designator(),
                    v.name(),
                    v.type(),
                    v.airspaceClass(),
                    v.boundary(),
                    v.lowerLimit(),
                    "EKCH-CTR-SYN".equals(v.designator())
                        ? VerticalLimit.amslFeet(ctrCeilingAmslFt)
                        : v.upperLimit(),
                    v.activity(),
                    window,
                    v.synthetic()))
        .toList();
  }

  private static AirspaceVolume findCtr(List<AirspaceVolume> volumes) {
    return volumes.stream()
        .filter(v -> "EKCH-CTR-SYN".equals(v.designator()))
        .findFirst()
        .orElseThrow();
  }
}
