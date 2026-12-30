package dk.helitrack.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dk.helitrack.adapter.out.persistence.PositionPartitionManager.PartitionExpiryResult;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Integration and performance tests for Sub-Task 2.2.1 (ADR-0007, {@code HT-TRL-01}) against real
 * PostgreSQL 17 + PostGIS 3.7:
 *
 * <ul>
 *   <li>Verifies daily RANGE partitions with inherited BRIN (time) and GiST (3D position) indexes.
 *   <li>Verifies the 48-hour minimum retention floor cannot be bypassed in Java or SQL.
 *   <li>Verifies sustained ingestion throughput &gt;= 5,000 positions/second into a daily partition.
 *   <li>Verifies dropping an expired populated daily partition completes in strictly under 1 s.
 * </ul>
 */
@Testcontainers
@SpringBootTest(properties = {"spring.config.import="})
class PartitionedPositionStoreTest {

  private static final Logger log = LoggerFactory.getLogger(PartitionedPositionStoreTest.class);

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

  @Autowired private PositionPartitionManager partitionManager;
  @Autowired private JdbcTemplate jdbcTemplate;

  @Test
  @Tag("HT-TRL-01")
  @DisplayName(
      "HT-TRL-01: Daily partitions inherit BRIN + GiST, enforce >= 48h retention floor, and drop expired day in < 1 s")
  void dailyPartitionsEnforceRetentionFloorAndDropInUnderOneSecond() {
    // 1. Both Java and SQL must reject retention shorter than 48 hours (HT-TRL-01).
    Instant now = Instant.parse("2026-12-30T12:00:00Z");
    assertThatThrownBy(() -> partitionManager.dropExpiredPartitions(now, Duration.ofHours(47)))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("48 hours");

    assertThatThrownBy(
            () ->
                jdbcTemplate.queryForList(
                    "SELECT drop_expired_position_report_partitions(24, TIMESTAMPTZ '2026-12-30T12:00:00Z')"))
        .hasMessageContaining("48 hours");

    // 2. Create 6 daily partitions: Dec 25..Dec 30, 2026.
    List<String> created =
        partitionManager.ensureDailyPartitions(
            LocalDate.of(2026, 12, 25), LocalDate.of(2026, 12, 30));
    assertThat(created)
        .containsExactly(
            "position_report_2026_12_25",
            "position_report_2026_12_26",
            "position_report_2026_12_27",
            "position_report_2026_12_28",
            "position_report_2026_12_29",
            "position_report_2026_12_30");

    // Verify BRIN on time and GiST on position exist on child daily partitions.
    List<String> childIndexDefs =
        jdbcTemplate.queryForList(
            """
            SELECT indexdef
            FROM pg_indexes
            WHERE schemaname = 'helitrack'
              AND tablename = 'position_report_2026_12_25'
            """,
            String.class);
    assertThat(childIndexDefs)
        .anyMatch(def -> def.toLowerCase().contains("using brin (time_of_applicability)"))
        .anyMatch(def -> def.toLowerCase().contains("using gist (\"position\")")
            || def.toLowerCase().contains("using gist (position)"));

    // 3. Seed parent reference rows + 50,000 rows into Dec 25 (expired) and 10 rows into Dec 28/29/30 (retained).
    jdbcTemplate.update(
        """
        INSERT INTO helitrack.surveillance_source (source_id, provenance)
        VALUES ('sim-partition-test', 'SIMULATED')
        ON CONFLICT DO NOTHING
        """);
    jdbcTemplate.update(
        """
        INSERT INTO helitrack.aircraft (icao24, last_callsign)
        VALUES ('458901', 'SIMPART1')
        ON CONFLICT DO NOTHING
        """);

    long insertStartNanos = System.nanoTime();
    jdbcTemplate.execute(
        """
        INSERT INTO helitrack.position_report (
          icao24, source_id, time_of_applicability, time_of_receipt,
          position, position_z_reference
        )
        SELECT
          '458901',
          'sim-partition-test',
          TIMESTAMPTZ '2026-12-25T00:00:00Z' + (g * INTERVAL '1 second'),
          TIMESTAMPTZ '2026-12-25T00:00:01Z' + (g * INTERVAL '1 second'),
          ST_SetSRID(ST_MakePoint(8.55 + (g % 100) * 0.001, 55.52 + (g % 100) * 0.001, 450.0), 4326),
          'WGS84_ELLIPSOID'
        FROM generate_series(1, 50000) AS g
        """);
    long insertElapsedMs =
        Math.max(1L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - insertStartNanos));
    double rowsPerSecond = (50_000.0 * 1_000.0) / insertElapsedMs;

    // Seed retained rows in Dec 28 (inside 48h window from Dec 30 12:00Z -> Dec 28 12:00Z), Dec 29, Dec 30.
    jdbcTemplate.execute(
        """
        INSERT INTO helitrack.position_report (
          icao24, source_id, time_of_applicability, time_of_receipt,
          position, position_z_reference
        )
        VALUES
          ('458901', 'sim-partition-test', TIMESTAMPTZ '2026-12-28T13:00:00Z', TIMESTAMPTZ '2026-12-28T13:00:01Z', ST_SetSRID(ST_MakePoint(8.55, 55.52, 450.0), 4326), 'WGS84_ELLIPSOID'),
          ('458901', 'sim-partition-test', TIMESTAMPTZ '2026-12-29T12:00:00Z', TIMESTAMPTZ '2026-12-29T12:00:01Z', ST_SetSRID(ST_MakePoint(8.56, 55.53, 460.0), 4326), 'WGS84_ELLIPSOID'),
          ('458901', 'sim-partition-test', TIMESTAMPTZ '2026-12-30T11:30:00Z', TIMESTAMPTZ '2026-12-30T11:30:01Z', ST_SetSRID(ST_MakePoint(8.57, 55.54, 470.0), 4326), 'WGS84_ELLIPSOID')
        """);

    // Verify 50,000 rows landed directly in the Dec 25 child partition.
    Integer dec25Count =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM helitrack.position_report_2026_12_25", Integer.class);
    assertThat(dec25Count).isEqualTo(50_000);

    // 4. Expire with 48h retention at 2026-12-30T12:00:00Z -> cutoff = 2026-12-28T12:00:00Z.
    // Dec 25 (end Dec 26 00:00Z), Dec 26 (end Dec 27 00:00Z), Dec 27 (end Dec 28 00:00Z) are <= cutoff -> DROPPED.
    // Dec 28 (end Dec 29 00:00Z > cutoff), Dec 29, Dec 30 -> KEPT (never loses a < 48h position!).
    PartitionExpiryResult expiry =
        partitionManager.dropExpiredPartitions(now, Duration.ofHours(48));

    log.info(
        "HT-TRL-01 partitioned store: ingested 50,000 rows in {} ms ({} pos/s); dropped {} partition(s) in {} ms",
        insertElapsedMs,
        Math.round(rowsPerSecond),
        expiry.droppedPartitions().size(),
        expiry.elapsedMs());

    assertThat(rowsPerSecond)
        .as("Daily partitioned ingest throughput must reach >= 5,000 positions/s")
        .isGreaterThanOrEqualTo(5_000.0);
    assertThat(expiry.droppedPartitions())
        .containsExactly(
            "position_report_2026_12_25",
            "position_report_2026_12_26",
            "position_report_2026_12_27");
    assertThat(expiry.elapsedMs())
        .as("Dropping a populated daily partition must take strictly under 1,000 ms")
        .isLessThan(1_000L);

    // Retained partitions and all 3 recent rows remain intact.
    assertThat(partitionManager.listDailyPartitions())
        .containsExactly(
            "position_report_2026_12_28",
            "position_report_2026_12_29",
            "position_report_2026_12_30");
    Integer remainingRows =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM helitrack.position_report WHERE source_id = 'sim-partition-test'",
            Integer.class);
    assertThat(remainingRows).isEqualTo(3);
  }
}
