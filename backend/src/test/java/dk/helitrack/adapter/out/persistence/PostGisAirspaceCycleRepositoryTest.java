package dk.helitrack.adapter.out.persistence;

import static dk.helitrack.domain.release.ReleaseLabel.OPEN;
import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.adapter.in.web.AirspaceController;
import dk.helitrack.adapter.out.airspace.AirspaceDatasetLoader;
import dk.helitrack.application.airspace.AirspaceCatalogService;
import dk.helitrack.application.airspace.AirspaceDetectionPort;
import dk.helitrack.application.airspace.TemporaryActivationRegistry;
import dk.helitrack.domain.airspace.AircraftVerticalState;
import dk.helitrack.domain.airspace.AirspaceAlertEvent;
import dk.helitrack.domain.airspace.AirspaceAlertStateMachine;
import dk.helitrack.domain.airspace.AirspaceAlertTransition;
import dk.helitrack.domain.airspace.AirspaceDetectionResult;
import dk.helitrack.domain.airspace.AirspaceVolume;
import dk.helitrack.domain.airspace.TemporaryActivation;
import dk.helitrack.domain.airspace.ValidityWindow;
import dk.helitrack.domain.airspace.VerticalLimit;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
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
 * PostGIS Testcontainers integration test for Sub-Tasks 2.5.2 ({@code HT-AIR-03}) and 2.5.6
 * (Temporary areas — manual and NOTAM Q-line activations): proves cycle-aware AIRAC switching and
 * that restricted areas raise alerts strictly inside their temporary activation windows.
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
  @Autowired private AirspaceDetectionPort detectionPort;
  @Autowired private TemporaryActivationRegistry activationRegistry;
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
    assertThat(catalogService.loadedCycles(OPEN)).containsExactly("2026-12", "2026-13", "2027-01");

    // Query for LAST MONTH (2026-11-30) returns cycle 2026-12 (1,500 ft AMSL).
    AirspaceVolume lastMonthCtr =
        findCtr(catalogService.volumesValidOn(LocalDate.of(2026, 11, 30), OPEN));
    assertThat(lastMonthCtr.validity().airacCycle()).isEqualTo("2026-12");
    assertThat(lastMonthCtr.upperLimit().value()).isEqualTo(1500.0);

    // Query for TODAY (2026-12-30) returns current cycle 2026-13 (2,000 ft AMSL) — NOT pre-loaded 2027-01.
    AirspaceVolume todayCtr =
        findCtr(catalogService.volumesValidAt(Instant.parse("2026-12-30T12:00:00Z"), OPEN));
    assertThat(todayCtr.validity().airacCycle()).isEqualTo("2026-13");
    assertThat(todayCtr.upperLimit().value()).isEqualTo(2000.0);

    // Query on NEXT cycle's effective date (2027-01-21) switches automatically to 2027-01 (2,500 ft AMSL).
    AirspaceVolume nextCycleCtr =
        findCtr(catalogService.volumesValidOn(LocalDate.of(2027, 1, 21), OPEN));
    assertThat(nextCycleCtr.validity().airacCycle()).isEqualTo("2027-01");
    assertThat(nextCycleCtr.upperLimit().value()).isEqualTo(2500.0);

    // Verify REST API returns last month's exact version via /api/v1/airspace/volumes?date=2026-11-30.
    ResponseEntity<AirspaceController.AirspaceVolumesResponse> apiResponse =
        airspaceController.volumes(null, "2026-11-30", null);
    assertThat(apiResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(apiResponse.getBody()).isNotNull();
    assertThat(findCtr(apiResponse.getBody().volumes()).validity().airacCycle())
        .isEqualTo("2026-12");
  }

  @Test
  @Tag("HT-AIR-01")
  @DisplayName(
      "2.5.6: PostGIS detector + REST API raise restricted-area alerts only inside NOTAM window")
  void notamActivationThroughRestAndPostGisRaisesAlertsOnlyInsideWindow() {
    activationRegistry.clear();
    catalogService.loadCycle(datasetLoader.loadDefaultSyntheticDataset());

    String notam =
        """
        (A0555/26 NOTAMN
        Q) EKDK/QRTCA/IV/BO/W/000/035/5508N01454E015
        A) EKDK B) 2612271000 C) 2612271200
        E) EKR-101-SYN ACTIVATED FOR OFFSHORE HELICOPTER DRILL)
        """;

    ResponseEntity<TemporaryActivation> created =
        airspaceController.activateFromNotam(
            new AirspaceController.NotamActivationRequest(notam, null));
    assertThat(created.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(created.getBody()).isNotNull();
    assertThat(created.getBody().designator()).isEqualTo("EKR-101-SYN");

    // Point inside EKR-101-SYN (55.13 N, 14.90 E) at 1,500 ft AMSL on Sunday 2026-12-27.
    AircraftVerticalState state = new AircraftVerticalState(1500.0, 1500.0, 1500.0);
    AirspaceAlertStateMachine sm =
        new AirspaceAlertStateMachine(
            250.0,
            Duration.ofSeconds(10),
            Clock.fixed(Instant.parse("2026-12-27T10:00:00Z"), ZoneOffset.UTC));

    // Before window (09:50Z): detector reports active=false -> zero alerts; 3D API shows inactive.
    Instant before = Instant.parse("2026-12-27T09:50:00Z");
    AirspaceDetectionResult detBefore =
        detectionPort.evaluateVolume("EKR-101-SYN", 55.13, 14.90, state, before, 2000.0);
    assertThat(detBefore.active()).isFalse();
    assertThat(sm.evaluate("458901", detBefore, before)).isEmpty();

    // Inside window (10:30Z): detector reports active=true -> ENTERED alert; 3D API shows active.
    Instant inside = Instant.parse("2026-12-27T10:30:00Z");
    AirspaceDetectionResult detInside =
        detectionPort.evaluateVolume("EKR-101-SYN", 55.13, 14.90, state, inside, 2000.0);
    assertThat(detInside.active()).isTrue();
    Optional<AirspaceAlertEvent> alert = sm.evaluate("458901", detInside, inside);
    assertThat(alert).isPresent();
    assertThat(alert.get().transition()).isEqualTo(AirspaceAlertTransition.ENTERED);

    List<AirspaceController.AirspaceVolume3dView> views3d =
        airspaceController.volumesFor3d(inside.toString(), null).getBody();
    assertThat(views3d).isNotNull();
    assertThat(
            views3d.stream()
                .filter(v -> v.designator().equals("EKR-101-SYN"))
                .findFirst()
                .orElseThrow()
                .active())
        .isTrue();

    // After window (12:05Z): detector reports active=false -> EXITED and no alert for new aircraft.
    Instant after = Instant.parse("2026-12-27T12:05:00Z");
    AirspaceDetectionResult detAfter =
        detectionPort.evaluateVolume("EKR-101-SYN", 55.13, 14.90, state, after, 2000.0);
    assertThat(detAfter.active()).isFalse();
    assertThat(sm.evaluate("458902", detAfter, after)).isEmpty();

    activationRegistry.clear();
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
                    v.synthetic(), v.label()))
        .toList();
  }

  private static AirspaceVolume findCtr(List<AirspaceVolume> volumes) {
    return volumes.stream()
        .filter(v -> "EKCH-CTR-SYN".equals(v.designator()))
        .findFirst()
        .orElseThrow();
  }
}
