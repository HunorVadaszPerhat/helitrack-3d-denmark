package dk.helitrack.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.adapter.out.airspace.AirspaceDatasetLoader;
import dk.helitrack.application.airspace.AirspaceCatalogService;
import dk.helitrack.application.airspace.AirspaceDetectionPort;
import dk.helitrack.domain.airspace.AircraftVerticalState;
import dk.helitrack.domain.airspace.AirspaceDetectionResult;
import dk.helitrack.domain.airspace.AirspaceProximity;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * PostGIS Testcontainers golden-set verification for Sub-Task 2.5.3 ({@code HT-AIR-02}):
 * verifies 40 hand-crafted points (inside, on the edge, approaching via geography ST_DWithin,
 * above, below, and outside) across CTR, TMA, Military, and HTZ volumes with strict datum-accurate
 * vertical evaluation (SFC, AGL, AMSL, FL).
 */
@Testcontainers
@SpringBootTest(properties = {"spring.config.import="})
class PostGisAirspaceDetectionGoldenSetTest {

  private static final DockerImageName POSTGIS_IMAGE =
      DockerImageName.parse("postgis/postgis:17-3.7").asCompatibleSubstituteFor("postgres");

  private static final Instant EVAL_TIME = Instant.parse("2026-12-30T10:00:00Z");
  private static final double APPROACH_BUFFER_M = 2_000.0;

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
  @Autowired private AirspaceDetectionPort detector;

  private record GoldenCase(
      String id,
      String designator,
      double lat,
      double lon,
      double pressureAltFt,
      double mslFt,
      double aglFt,
      AirspaceProximity expected) {}

  @Test
  @Tag("HT-AIR-02")
  @DisplayName(
      "HT-AIR-02: 40-point golden set (inside, edge, approaching, above, below, outside) is 100% correct")
  void fortyPointGoldenSetIsCompletelyCorrect() {
    catalogService.loadCycle(datasetLoader.loadDefaultSyntheticDataset());

    List<GoldenCase> goldenSet =
        List.of(
            // --- 10 INSIDE points (various volumes & 990 hPa low-pressure datum cases) ---
            new GoldenCase("01-CTR-center", "EKCH-CTR-SYN", 55.62, 12.62, 1000, 1000, 983, AirspaceProximity.INSIDE),
            new GoldenCase("02-CTR-low-qnh-990", "EKCH-CTR-SYN", 55.62, 12.62, 1800, 1159, 1142, AirspaceProximity.INSIDE),
            new GoldenCase("03-CTR-near-sfc", "EKCH-CTR-SYN", 55.60, 12.60, 50, 50, 33, AirspaceProximity.INSIDE),
            new GoldenCase("04-CTR-sw-interior", "EKCH-CTR-SYN", 55.55, 12.46, 800, 800, 780, AirspaceProximity.INSIDE),
            new GoldenCase("05-TMA-mid", "EKCH-TMA-SYN", 55.62, 12.62, 5000, 5000, 4983, AirspaceProximity.INSIDE),
            new GoldenCase("06-TMA-high-qnh-below-FL095", "EKCH-TMA-SYN", 55.70, 12.20, 9400, 9900, 9800, AirspaceProximity.INSIDE),
            new GoldenCase("07-MIL-mid", "EKM-301-SYN", 55.25, 9.25, 5000, 5000, 4850, AirspaceProximity.INSIDE),
            new GoldenCase("08-MIL-just-above-agl-floor", "EKM-301-SYN", 55.25, 9.25, 1200, 1200, 1050, AirspaceProximity.INSIDE),
            new GoldenCase("09-HTZ-tyra-center", "EKHTZ-401-SYN", 55.72, 4.80, 1200, 1200, 1200, AirspaceProximity.INSIDE),
            new GoldenCase("10-HTZ-low-hover", "EKHTZ-401-SYN", 55.72, 4.80, 150, 150, 150, AirspaceProximity.INSIDE),

            // --- 8 ON-THE-EDGE points (exact polygon edges, vertices, floor & ceiling -> INSIDE) ---
            new GoldenCase("11-CTR-south-edge", "EKCH-CTR-SYN", 55.52, 12.62, 800, 800, 780, AirspaceProximity.INSIDE),
            new GoldenCase("12-CTR-north-edge", "EKCH-CTR-SYN", 55.72, 12.62, 800, 800, 780, AirspaceProximity.INSIDE),
            new GoldenCase("13-CTR-west-edge", "EKCH-CTR-SYN", 55.62, 12.42, 800, 800, 780, AirspaceProximity.INSIDE),
            new GoldenCase("14-CTR-east-edge", "EKCH-CTR-SYN", 55.62, 12.82, 800, 800, 780, AirspaceProximity.INSIDE),
            new GoldenCase("15-CTR-sw-vertex", "EKCH-CTR-SYN", 55.52, 12.42, 800, 800, 780, AirspaceProximity.INSIDE),
            new GoldenCase("16-CTR-exact-sfc-floor", "EKCH-CTR-SYN", 55.62, 12.62, 17, 17, 0, AirspaceProximity.INSIDE),
            new GoldenCase("17-CTR-exact-1500-amsl-ceiling", "EKCH-CTR-SYN", 55.62, 12.62, 1500, 1500, 1483, AirspaceProximity.INSIDE),
            new GoldenCase("18-TMA-exact-FL095-ceiling", "EKCH-TMA-SYN", 55.62, 12.62, 9500, 9500, 9483, AirspaceProximity.INSIDE),

            // --- 8 APPROACHING points (outside polygon, within 2,000 m geodesic buffer) ---
            new GoldenCase("19-CTR-approach-south", "EKCH-CTR-SYN", 55.51, 12.62, 800, 800, 780, AirspaceProximity.APPROACHING),
            new GoldenCase("20-CTR-approach-north", "EKCH-CTR-SYN", 55.73, 12.62, 800, 800, 780, AirspaceProximity.APPROACHING),
            new GoldenCase("21-CTR-approach-west", "EKCH-CTR-SYN", 55.62, 12.40, 800, 800, 780, AirspaceProximity.APPROACHING),
            new GoldenCase("22-CTR-approach-east", "EKCH-CTR-SYN", 55.62, 12.84, 800, 800, 780, AirspaceProximity.APPROACHING),
            new GoldenCase("23-TMA-approach-west", "EKCH-TMA-SYN", 55.60, 11.88, 3000, 3000, 2850, AirspaceProximity.APPROACHING),
            new GoldenCase("24-MIL-approach-north", "EKM-301-SYN", 55.46, 9.25, 3000, 3000, 2850, AirspaceProximity.APPROACHING),
            new GoldenCase("25-HTZ-approach-south", "EKHTZ-401-SYN", 55.61, 4.80, 1000, 1000, 1000, AirspaceProximity.APPROACHING),
            new GoldenCase("26-HTZ-approach-east", "EKHTZ-401-SYN", 55.72, 5.00, 1000, 1000, 1000, AirspaceProximity.APPROACHING),

            // --- 6 ABOVE points (horizontally inside, vertically above ceiling in published datum) ---
            new GoldenCase("27-CTR-above-amsl", "EKCH-CTR-SYN", 55.62, 12.62, 1600, 1600, 1583, AirspaceProximity.ABOVE),
            new GoldenCase("28-CTR-high-qnh-above-amsl", "EKCH-CTR-SYN", 55.62, 12.62, 1300, 1650, 1633, AirspaceProximity.ABOVE),
            new GoldenCase("29-TMA-above-FL095-by-pressure", "EKCH-TMA-SYN", 55.62, 12.62, 9600, 9000, 8983, AirspaceProximity.ABOVE),
            new GoldenCase("30-TMA-well-above", "EKCH-TMA-SYN", 55.62, 12.62, 12000, 12000, 11983, AirspaceProximity.ABOVE),
            new GoldenCase("31-MIL-above-FL195", "EKM-301-SYN", 55.25, 9.25, 19600, 19600, 19450, AirspaceProximity.ABOVE),
            new GoldenCase("32-HTZ-above-2000-amsl", "EKHTZ-401-SYN", 55.72, 4.80, 2100, 2100, 2100, AirspaceProximity.ABOVE),

            // --- 4 BELOW points (horizontally inside, vertically below floor in published datum) ---
            new GoldenCase("33-TMA-below-1500-amsl", "EKCH-TMA-SYN", 55.62, 12.62, 1400, 1400, 1383, AirspaceProximity.BELOW),
            new GoldenCase("34-TMA-low-qnh-below-amsl", "EKCH-TMA-SYN", 55.62, 12.62, 1800, 1159, 1142, AirspaceProximity.BELOW),
            new GoldenCase("35-MIL-below-1000-agl", "EKM-301-SYN", 55.25, 9.25, 1100, 1100, 950, AirspaceProximity.BELOW),
            new GoldenCase("36-MIL-low-level-below-agl", "EKM-301-SYN", 55.25, 9.25, 500, 500, 350, AirspaceProximity.BELOW),

            // --- 4 OUTSIDE points (beyond 2,000 m buffer or vertically outside buffer) ---
            new GoldenCase("37-CTR-far-west-roskilde", "EKCH-CTR-SYN", 55.5856, 12.1314, 1000, 1000, 854, AirspaceProximity.OUTSIDE),
            new GoldenCase("38-CTR-far-south", "EKCH-CTR-SYN", 55.45, 12.62, 1000, 1000, 980, AirspaceProximity.OUTSIDE),
            new GoldenCase("39-CTR-near-horizontally-but-above", "EKCH-CTR-SYN", 55.51, 12.62, 2500, 2500, 2480, AirspaceProximity.OUTSIDE),
            new GoldenCase("40-HTZ-esbjerg-far-east", "EKHTZ-401-SYN", 55.5259, 8.5534, 1000, 1000, 903, AirspaceProximity.OUTSIDE));

    assertThat(goldenSet).hasSize(40);

    for (GoldenCase tc : goldenSet) {
      AircraftVerticalState vertical =
          new AircraftVerticalState(tc.pressureAltFt(), tc.mslFt(), tc.aglFt());
      AirspaceDetectionResult result =
          detector.evaluateVolume(
              tc.designator(), tc.lat(), tc.lon(), vertical, EVAL_TIME, APPROACH_BUFFER_M);
      assertThat(result.proximity())
          .as("Golden point %s (%s at %.4f, %.4f)", tc.id(), tc.designator(), tc.lat(), tc.lon())
          .isEqualTo(tc.expected());
    }

    // Also confirm evaluatePoint returns matching nearby/intersecting volumes via GiST + ST_DWithin.
    List<AirspaceDetectionResult> kastrupHits =
        detector.evaluatePoint(
            55.62, 12.62, new AircraftVerticalState(1000, 1000, 983), EVAL_TIME, APPROACH_BUFFER_M);
    assertThat(kastrupHits)
        .anyMatch(
            r ->
                "EKCH-CTR-SYN".equals(r.volume().designator())
                    && r.proximity() == AirspaceProximity.INSIDE);
  }
}
