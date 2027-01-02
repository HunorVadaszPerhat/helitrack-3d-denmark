package dk.helitrack.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import jakarta.persistence.EntityManager;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.PrecisionModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Integration tests against a real PostgreSQL 17 + PostGIS 3.7 container verifying Sub-Task 1.2.4:
 *
 * <ul>
 *   <li>Flyway migrations run cleanly from an empty database (V1 -> V2) and from the previous
 *       version (V1 with live rows -> V2).
 *   <li>Hibernate Spatial 7.4.18 + JTS 1.19.0 validate against and round-trip {@code
 *       geometry(PointZ, 4326)}.
 *   <li>PostgreSQL query planner uses the GiST spatial index for a bounding box around Kastrup
 *       (EKCH).
 * </ul>
 */
@Testcontainers
@SpringBootTest(properties = {"spring.config.import="})
class SpatialSchemaMigrationTest {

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

  @Autowired private DataSource dataSource;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private EntityManager entityManager;
  @Autowired private TransactionTemplate transactionTemplate;

  @Test
  @Tag("HT-DOM-02")
  @DisplayName("Empty-database migration creates PointZ(4326) schema and Hibernate Spatial round-trips 3D Point")
  void migratesFromEmptyAndRoundTripsPointZThroughHibernateSpatial() {
    Map<String, Object> geomMeta =
        jdbcTemplate.queryForMap(
            """
            SELECT coord_dimension, srid, type
            FROM public.geometry_columns
            WHERE f_table_schema = 'helitrack'
              AND f_table_name = 'position_report'
              AND f_geometry_column = 'position'
            """);

    assertThat(((Number) geomMeta.get("coord_dimension")).intValue()).isEqualTo(3);
    assertThat(((Number) geomMeta.get("srid")).intValue()).isEqualTo(4326);
    assertThat(geomMeta.get("type")).isEqualTo("POINT");

    // Round-trip a 3D JTS Point over Kastrup (EKCH) via Hibernate Spatial 7.4.18 + JTS 1.19.0.
    GeometryFactory geometryFactory = new GeometryFactory(new PrecisionModel(), 4326);
    Point kastrupPoint = geometryFactory.createPoint(new Coordinate(12.6560, 55.6180, 457.2));
    Instant t0 = Instant.parse("2026-12-29T12:00:00Z");

    Long savedId =
        transactionTemplate.execute(
            status -> {
              entityManager.merge(
                  new SurveillanceSourceEntity(
                      "simulator-ekch", "SIMULATED", "Kastrup test scenario", t0));
              entityManager.merge(
                  new AircraftEntity("4581A2", "OYHTK1", "EC35", (short) 8, t0, t0));
              PositionReportEntity report =
                  new PositionReportEntity(
                      "4581A2",
                      "simulator-ekch",
                      t0,
                      t0.plusSeconds(1),
                      kastrupPoint,
                      "WGS84_ELLIPSOID",
                      1500.0,
                      "FEET",
                      "STANDARD_PRESSURE_1013_25_HPA",
                      457.2,
                      "METRES",
                      "WGS84_ELLIPSOID",
                      "OYHTK1",
                      "7000",
                      120.0,
                      270.0,
                      (short) 8,
                      (short) 9,
                      (short) 3,
                      false);
              entityManager.persist(report);
              entityManager.flush();
              entityManager.clear();
              return report.getId();
            });

    PositionReportEntity reloaded =
        transactionTemplate.execute(
            status -> entityManager.find(PositionReportEntity.class, savedId));

    assertThat(reloaded).isNotNull();
    assertThat(reloaded.getPosition().getSRID()).isEqualTo(4326);
    assertThat(reloaded.getPosition().getX()).isCloseTo(12.6560, within(1e-6));
    assertThat(reloaded.getPosition().getY()).isCloseTo(55.6180, within(1e-6));
    assertThat(reloaded.getPosition().getCoordinate().getZ()).isCloseTo(457.2, within(1e-6));
    assertThat(reloaded.getPressureAltitudeUnit()).isEqualTo("FEET");
    assertThat(reloaded.getPressureAltitudeReference())
        .isEqualTo("STANDARD_PRESSURE_1013_25_HPA");
    assertThat(reloaded.getGeometricAltitudeReference()).isEqualTo("WGS84_ELLIPSOID");
  }

  @Test
  @Tag("HT-DOM-01")
  @Tag("HT-DOM-02")
  @DisplayName("Database constraints enforce ICAO24, squawk, track, and altitude-unit completeness")
  void databaseConstraintsRejectInvalidDomainValues() {
    assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    "INSERT INTO helitrack.aircraft (icao24) VALUES ('ZZZZZZ')"))
        .isInstanceOf(DataIntegrityViolationException.class);

    Instant t = Instant.parse("2026-12-29T12:05:00Z");
    jdbcTemplate.update(
        """
        INSERT INTO helitrack.surveillance_source (source_id, provenance)
        VALUES ('simulator-constraints', 'SIMULATED')
        ON CONFLICT DO NOTHING
        """);
    jdbcTemplate.update(
        """
        INSERT INTO helitrack.aircraft (icao24)
        VALUES ('4582B1')
        ON CONFLICT DO NOTHING
        """);

    // Reject invalid octal squawk 7800
    assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    """
                    INSERT INTO helitrack.position_report (
                      icao24, source_id, time_of_applicability, time_of_receipt,
                      position, position_z_reference, squawk
                    ) VALUES (
                      '4582B1', 'simulator-constraints', ?, ?,
                      ST_SetSRID(ST_MakePoint(12.65, 55.61, 300.0), 4326),
                      'WGS84_ELLIPSOID', '7800'
                    )
                    """,
                    java.sql.Timestamp.from(t),
                    java.sql.Timestamp.from(t.plusSeconds(1))))
        .isInstanceOf(DataIntegrityViolationException.class);

    // Reject invalid track 361 deg
    assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    """
                    INSERT INTO helitrack.position_report (
                      icao24, source_id, time_of_applicability, time_of_receipt,
                      position, position_z_reference, true_track_deg
                    ) VALUES (
                      '4582B1', 'simulator-constraints', ?, ?,
                      ST_SetSRID(ST_MakePoint(12.65, 55.61, 300.0), 4326),
                      'WGS84_ELLIPSOID', 361.0
                    )
                    """,
                    java.sql.Timestamp.from(t.plusSeconds(1)),
                    java.sql.Timestamp.from(t.plusSeconds(2))))
        .isInstanceOf(DataIntegrityViolationException.class);

    // Reject pressure altitude without unit/reference (HT-DOM-02)
    assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    """
                    INSERT INTO helitrack.position_report (
                      icao24, source_id, time_of_applicability, time_of_receipt,
                      position, position_z_reference, pressure_altitude_value
                    ) VALUES (
                      '4582B1', 'simulator-constraints', ?, ?,
                      ST_SetSRID(ST_MakePoint(12.65, 55.61, 300.0), 4326),
                      'WGS84_ELLIPSOID', 1500.0
                    )
                    """,
                    java.sql.Timestamp.from(t.plusSeconds(2)),
                    java.sql.Timestamp.from(t.plusSeconds(3))))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  @DisplayName("Flyway migrates cleanly from previous version (V1 with existing data -> V2)")
  void migratesCleanlyFromPreviousVersionV1ToV2() throws Exception {
    String upgradeSchema = "helitrack_upgrade_test";
    try (Connection conn = dataSource.getConnection();
        Statement stmt = conn.createStatement()) {
      stmt.execute("DROP SCHEMA IF EXISTS " + upgradeSchema + " CASCADE");
      stmt.execute("CREATE SCHEMA " + upgradeSchema);
    }

    // Step 1: Migrate empty schema to V1 only.
    Flyway v1Flyway =
        Flyway.configure()
            .dataSource(dataSource)
            .schemas(upgradeSchema)
            .defaultSchema(upgradeSchema)
            .locations("classpath:db/migration")
            .placeholders(Map.of("app_role", "helitrack_app", "audit_role", "helitrack_audit"))
            .target("1")
            .load();
    MigrateResult v1Result = v1Flyway.migrate();
    assertThat(v1Result.migrationsExecuted).isEqualTo(1);
    assertThat(v1Result.targetSchemaVersion).isEqualTo("1");

    // Step 2: Populate V1 tables with live rows prior to upgrading.
    jdbcTemplate.update(
        "INSERT INTO helitrack_upgrade_test.surveillance_source (source_id, provenance) VALUES ('simulator-v1', 'SIMULATED')");
    jdbcTemplate.update(
        "INSERT INTO helitrack_upgrade_test.aircraft (icao24, last_callsign) VALUES ('4590AA', 'OYV101')");
    jdbcTemplate.update(
        """
        INSERT INTO helitrack_upgrade_test.position_report (
          icao24, source_id, time_of_applicability, time_of_receipt,
          position, position_z_reference
        ) VALUES (
          '4590AA', 'simulator-v1', '2026-12-29T10:00:00Z', '2026-12-29T10:00:01Z',
          public.ST_SetSRID(public.ST_MakePoint(12.1314, 55.5856, 457.2), 4326),
          'WGS84_ELLIPSOID'
        )
        """);

    // Step 3: Upgrade from V1 to latest (V2 -> V3 partitioned) and confirm data survival + GiST index creation.
    Flyway latestFlyway =
        Flyway.configure()
            .dataSource(dataSource)
            .schemas(upgradeSchema)
            .defaultSchema(upgradeSchema)
            .locations("classpath:db/migration")
            .placeholders(Map.of("app_role", "helitrack_app", "audit_role", "helitrack_audit"))
            .load();
    MigrateResult upgradeResult = latestFlyway.migrate();
    assertThat(upgradeResult.migrationsExecuted).isGreaterThanOrEqualTo(2);
    assertThat(Integer.parseInt(upgradeResult.targetSchemaVersion)).isGreaterThanOrEqualTo(3);

    Integer survivingRows =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM helitrack_upgrade_test.position_report WHERE icao24 = '4590AA'",
            Integer.class);
    assertThat(survivingRows).isEqualTo(1);

    Integer gistIndexCount =
        jdbcTemplate.queryForObject(
            """
            SELECT count(*) FROM pg_indexes
            WHERE schemaname = 'helitrack_upgrade_test'
              AND tablename = 'position_report'
              AND indexname = 'idx_position_report_position_gist'
            """,
            Integer.class);
    assertThat(gistIndexCount).isEqualTo(1);
  }

  @Test
  @DisplayName("Query plan for a bounding box around Kastrup (EKCH) uses the GiST spatial index")
  void queryPlanForKastrupBoundingBoxUsesGistIndex() {
    jdbcTemplate.update(
        """
        INSERT INTO helitrack.surveillance_source (source_id, provenance)
        VALUES ('simulator-plan', 'SIMULATED')
        ON CONFLICT DO NOTHING
        """);
    jdbcTemplate.update(
        """
        INSERT INTO helitrack.aircraft (icao24, last_callsign)
        VALUES ('4583C3', 'OYPLAN')
        ON CONFLICT DO NOTHING
        """);

    // Seed 2,500 points across Denmark & North Sea (Esbjerg/Tyra/Aalborg/Bornholm) plus 20 around
    // Kastrup EKCH (55.618 N, 12.656 E) so the planner has realistic selectivity statistics.
    jdbcTemplate.execute(
        """
        INSERT INTO helitrack.position_report (
          icao24, source_id, time_of_applicability, time_of_receipt,
          position, position_z_reference
        )
        SELECT
          '4583C3',
          'simulator-plan',
          TIMESTAMPTZ '2026-12-29T08:00:00Z' + (g * INTERVAL '1 second'),
          TIMESTAMPTZ '2026-12-29T08:00:01Z' + (g * INTERVAL '1 second'),
          ST_SetSRID(
            ST_MakePoint(
              4.0 + ((g * 37) % 1000) * 0.008,
              54.5 + ((g * 53) % 1000) * 0.0033,
              300.0 + (g % 500)
            ),
            4326
          ),
          'WGS84_ELLIPSOID'
        FROM generate_series(1, 2500) AS g
        """);

    jdbcTemplate.execute(
        """
        INSERT INTO helitrack.position_report (
          icao24, source_id, time_of_applicability, time_of_receipt,
          position, position_z_reference
        )
        SELECT
          '4583C3',
          'simulator-plan',
          TIMESTAMPTZ '2026-12-29T09:00:00Z' + (g * INTERVAL '1 second'),
          TIMESTAMPTZ '2026-12-29T09:00:01Z' + (g * INTERVAL '1 second'),
          ST_SetSRID(
            ST_MakePoint(
              12.58 + (g * 0.005),
              55.58 + (g * 0.003),
              450.0
            ),
            4326
          ),
          'WGS84_ELLIPSOID'
        FROM generate_series(1, 20) AS g
        """);

    jdbcTemplate.execute("ANALYZE helitrack.position_report");

    // Bounding box around Kastrup EKCH (12.45 E..12.85 E, 55.50 N..55.75 N).
    List<String> planLines =
        jdbcTemplate.queryForList(
            """
            EXPLAIN (FORMAT TEXT)
            SELECT id, icao24, ST_X(position), ST_Y(position), ST_Z(position)
            FROM helitrack.position_report
            WHERE position && ST_MakeEnvelope(12.45, 55.50, 12.85, 55.75, 4326)
            """,
            String.class);

    String queryPlan = String.join("\n", planLines);
    assertThat(queryPlan)
        .as("Expected Kastrup bounding-box query plan to use GiST spatial index:\n%s", queryPlan)
        .contains("idx_position_report_position_gist")
        .doesNotContain("Seq Scan on position_report");

    Integer kastrupMatches =
        jdbcTemplate.queryForObject(
            """
            SELECT count(*)
            FROM helitrack.position_report
            WHERE position && ST_MakeEnvelope(12.45, 55.50, 12.85, 55.75, 4326)
            """,
            Integer.class);
    assertThat(kastrupMatches).isGreaterThanOrEqualTo(20);
  }
}
