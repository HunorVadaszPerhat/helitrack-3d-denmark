package dk.helitrack.adapter.in.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dk.helitrack.adapter.out.messaging.HeliTrackTopics;
import dk.helitrack.adapter.out.messaging.SurveillanceRawKafkaProducer;
import dk.helitrack.application.surveillance.PositionReportBatchStore;
import dk.helitrack.application.surveillance.PositionReportBatchStore.BatchPersistResult;
import dk.helitrack.domain.model.AltitudeUnit;
import dk.helitrack.domain.model.Callsign;
import dk.helitrack.domain.model.GeometricAltitude;
import dk.helitrack.domain.model.GroundSpeed;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.PressureAltitude;
import dk.helitrack.domain.model.ReportQuality;
import dk.helitrack.domain.model.SpeedUnit;
import dk.helitrack.domain.model.Squawk;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.model.TrueTrack;
import dk.helitrack.domain.model.Wgs84Position;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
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
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * End-to-end Testcontainers proof for Sub-Task 2.1.3 and requirement {@code HT-EVT-02}:
 *
 * <blockquote>
 * "The system shall neither lose nor duplicate a stored position when any single consumer fails."
 * </blockquote>
 *
 * <p>Verifies both mid-batch crash windows against real Apache Kafka 4.4.0 and PostgreSQL 17 +
 * PostGIS 3.7:
 *
 * <ol>
 *   <li>Consumer killed <b>after</b> PostGIS transaction commit and <b>before</b> Kafka {@code
 *       commitSync} (redelivery deduplicated by natural key {@code (icao24, source_id,
 *       time_of_applicability)}).
 *   <li>Consumer killed <b>before</b> PostGIS transaction commit (uncommitted Kafka offsets replayed
 *       by replacement consumer with zero gaps).
 * </ol>
 */
@Testcontainers
@SpringBootTest(properties = {"spring.config.import="})
class KafkaBatchedConsumerExactlyOnceTest {

  private static final Logger log =
      LoggerFactory.getLogger(KafkaBatchedConsumerExactlyOnceTest.class);

  private static final DockerImageName POSTGIS_IMAGE =
      DockerImageName.parse("postgis/postgis:17-3.7").asCompatibleSubstituteFor("postgres");

  @Container
  static final PostgreSQLContainer POSTGRES =
      new PostgreSQLContainer(POSTGIS_IMAGE)
          .withDatabaseName("helitrack")
          .withUsername("helitrack_owner")
          .withPassword("testcontainers-ephemeral-only");

  @Container
  static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.4.0");

  @DynamicPropertySource
  static void registerProperties(DynamicPropertyRegistry registry) {
    registry.add(
        "spring.datasource.url",
        () -> POSTGRES.getJdbcUrl() + "&currentSchema=helitrack,public");
    registry.add("spring.datasource.username", POSTGRES::getUsername);
    registry.add("spring.datasource.password", POSTGRES::getPassword);
    registry.add("spring.flyway.user", POSTGRES::getUsername);
    registry.add("spring.flyway.password", POSTGRES::getPassword);
    registry.add("spring.flyway.create-schemas", () -> "true");
  }

  @Autowired private PositionReportBatchStore batchStore;
  @Autowired private JdbcTemplate jdbcTemplate;

  @BeforeAll
  static void createCoreTopics() throws Exception {
    Properties adminProps = new Properties();
    adminProps.put(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
    try (AdminClient admin = AdminClient.create(adminProps)) {
      admin
          .createTopics(
              List.of(
                  HeliTrackTopics.surveillanceRawTopic(HeliTrackTopics.DEFAULT_PARTITIONS, (short) 1),
                  HeliTrackTopics.trackStateTopic(HeliTrackTopics.DEFAULT_PARTITIONS, (short) 1),
                  HeliTrackTopics.alertEventTopic(HeliTrackTopics.DEFAULT_PARTITIONS, (short) 1)))
          .all()
          .get(20, TimeUnit.SECONDS);
    }
  }

  @BeforeEach
  void cleanTables() {
    jdbcTemplate.update("DELETE FROM helitrack.position_report");
  }

  @Test
  @Tag("HT-EVT-02")
  @DisplayName(
      "HT-EVT-02: Killing consumer after DB commit and before Kafka commitSync leaves 0 gaps and 0 duplicates")
  void killingConsumerAfterDbCommitBeforeKafkaCommitLeavesNoGapAndNoDuplicate() throws Exception {
    List<PositionReport> produced = buildFleetReports("sim-crash-after-db", Instant.parse("2026-12-30T09:00:00Z"), 30);

    try (SurveillanceRawKafkaProducer producer =
        new SurveillanceRawKafkaProducer(KAFKA.getBootstrapServers())) {
      for (var future : producer.publishBatch(produced)) {
        future.get(10, TimeUnit.SECONDS);
      }
    }

    String groupId = "ht-evt-02-after-db-group";

    // Consumer 1 persists its first batch (max 10 records) into PostGIS, then crashes BEFORE commitSync.
    AtomicBoolean killed = new AtomicBoolean(false);
    try (SurveillanceRawBatchConsumer consumer1 =
        new SurveillanceRawBatchConsumer(
            KAFKA.getBootstrapServers(),
            groupId,
            "consumer-1-doomed",
            10,
            batchStore,
            () -> {
              killed.set(true);
              throw new SimulatedConsumerKillException("Killed after DB commit, before commitSync");
            })) {
      consumer1.subscribe();
      assertThatThrownBy(() -> drainUntilKilled(consumer1))
          .isInstanceOf(SimulatedConsumerKillException.class);
    }
    assertThat(killed).isTrue();

    int rowsAfterCrash = countRowsForSource("sim-crash-after-db");
    assertThat(rowsAfterCrash)
        .as("First batch should already be committed in PostgreSQL when consumer 1 crashed")
        .isBetween(1, 10);

    // Consumer 2 takes over in the same consumer group, re-reads uncommitted batch + remaining records.
    int totalInsertedByConsumer2 = 0;
    int totalDeduplicatedByConsumer2 = 0;
    try (SurveillanceRawBatchConsumer consumer2 =
        new SurveillanceRawBatchConsumer(
            KAFKA.getBootstrapServers(), groupId, "consumer-2-recovery", 10, batchStore)) {
      consumer2.subscribe();
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(25);
      while (System.nanoTime() < deadline && countRowsForSource("sim-crash-after-db") < 30) {
        BatchPersistResult res = consumer2.pollAndPersistOnce(Duration.ofMillis(250));
        totalInsertedByConsumer2 += res.inserted();
        totalDeduplicatedByConsumer2 += res.deduplicated();
      }
    }

    log.info(
        "HT-EVT-02 post-DB crash recovery: rowsAfterCrash={}, consumer2Inserted={}, consumer2Deduplicated={}",
        rowsAfterCrash,
        totalInsertedByConsumer2,
        totalDeduplicatedByConsumer2);

    assertThat(totalDeduplicatedByConsumer2)
        .as("Consumer 2 must deduplicate the re-delivered batch via the natural key")
        .isGreaterThanOrEqualTo(rowsAfterCrash);
    assertExactStoredMatchesProduced("sim-crash-after-db", produced);
  }

  @Test
  @Tag("HT-EVT-02")
  @DisplayName(
      "HT-EVT-02: Killing consumer mid-batch before DB commit leaves 0 gaps and 0 duplicates")
  void killingConsumerBeforeDbCommitLeavesNoGapAndNoDuplicate() throws Exception {
    List<PositionReport> produced = buildFleetReports("sim-crash-before-db", Instant.parse("2026-12-30T10:00:00Z"), 30);

    try (SurveillanceRawKafkaProducer producer =
        new SurveillanceRawKafkaProducer(KAFKA.getBootstrapServers())) {
      for (var future : producer.publishBatch(produced)) {
        future.get(10, TimeUnit.SECONDS);
      }
    }

    String groupId = "ht-evt-02-before-db-group";

    // Failing store simulates a mid-batch crash BEFORE PostgreSQL commits.
    PositionReportBatchStore crashingStore =
        reports -> {
          throw new SimulatedConsumerKillException("Killed mid-batch before DB commit");
        };

    try (SurveillanceRawBatchConsumer consumer1 =
        new SurveillanceRawBatchConsumer(
            KAFKA.getBootstrapServers(), groupId, "consumer-1-pre-db-crash", 10, crashingStore)) {
      consumer1.subscribe();
      assertThatThrownBy(() -> drainUntilKilled(consumer1))
          .isInstanceOf(SimulatedConsumerKillException.class);
    }

    assertThat(countRowsForSource("sim-crash-before-db")).isZero();

    // Replacement consumer takes over and persists all 30 reports with zero gaps and zero duplicates.
    try (SurveillanceRawBatchConsumer consumer2 =
        new SurveillanceRawBatchConsumer(
            KAFKA.getBootstrapServers(), groupId, "consumer-2-pre-db-recovery", 10, batchStore)) {
      consumer2.subscribe();
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(25);
      while (System.nanoTime() < deadline && countRowsForSource("sim-crash-before-db") < 30) {
        consumer2.pollAndPersistOnce(Duration.ofMillis(250));
      }
    }

    assertExactStoredMatchesProduced("sim-crash-before-db", produced);
  }

  private static void drainUntilKilled(SurveillanceRawBatchConsumer consumer) {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
    while (System.nanoTime() < deadline) {
      consumer.pollAndPersistOnce(Duration.ofMillis(250));
    }
    throw new AssertionError("Expected consumer to receive a batch and trigger simulated kill");
  }

  private int countRowsForSource(String sourceId) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM helitrack.position_report WHERE source_id = ?",
            Integer.class,
            sourceId);
    return count != null ? count : 0;
  }

  private void assertExactStoredMatchesProduced(String sourceId, List<PositionReport> produced) {
    List<String> storedKeys =
        jdbcTemplate.query(
            """
            SELECT icao24 || '|' || source_id || '|' ||
                   CAST(FLOOR(EXTRACT(EPOCH FROM time_of_applicability) * 1000) AS BIGINT)
            FROM helitrack.position_report
            WHERE source_id = ?
            """,
            (rs, rowNum) -> rs.getString(1),
            sourceId);

    Set<String> expectedKeys = new HashSet<>();
    for (PositionReport report : produced) {
      expectedKeys.add(
          report.icao24().hex()
              + "|"
              + report.source().sourceId()
              + "|"
              + report.timeOfApplicability().toEpochMilli());
    }

    assertThat(storedKeys)
        .as("Exactly one stored row per produced report (no gaps, no duplicates)")
        .hasSize(produced.size())
        .containsExactlyInAnyOrderElementsOf(expectedKeys);
  }

  private static List<PositionReport> buildFleetReports(
      String sourceId, Instant startTime, int totalCount) {
    List<Icao24> fleet = List.of(Icao24.of("458801"), Icao24.of("458802"), Icao24.of("458803"));
    List<PositionReport> reports = new ArrayList<>(totalCount);
    for (int i = 0; i < totalCount; i++) {
      Icao24 aircraft = fleet.get(i % fleet.size());
      Instant toa = startTime.plusSeconds(i * 2L);
      reports.add(
          new PositionReport(
              aircraft,
              toa,
              toa.plusMillis(200),
              SurveillanceSource.simulated(sourceId),
              new Wgs84Position(55.52 + (i * 0.001), 8.55 - (i * 0.002)),
              PressureAltitude.of(1500.0 + (i * 10.0), AltitudeUnit.FEET),
              GeometricAltitude.aboveEllipsoid(1620.0 + (i * 10.0), AltitudeUnit.FEET),
              Callsign.of("SIMH" + (i % fleet.size() + 1)),
              Squawk.of("7000"),
              GroundSpeed.of(130.0, SpeedUnit.KNOTS),
              TrueTrack.ofDegrees(276.0),
              null,
              ReportQuality.of(8, 9, 3, false)));
    }
    return reports;
  }

  private static final class SimulatedConsumerKillException extends RuntimeException {
    SimulatedConsumerKillException(String message) {
      super(message);
    }
  }
}
