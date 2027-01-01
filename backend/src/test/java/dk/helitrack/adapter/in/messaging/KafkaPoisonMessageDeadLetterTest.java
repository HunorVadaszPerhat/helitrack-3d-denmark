package dk.helitrack.adapter.in.messaging;

import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.adapter.in.messaging.SurveillanceRawBatchConsumer.BatchProcessResult;
import dk.helitrack.adapter.in.web.DeadLetterController;
import dk.helitrack.adapter.out.messaging.DeadLetterPublisher;
import dk.helitrack.adapter.out.messaging.HeliTrackTopics;
import dk.helitrack.adapter.out.messaging.KafkaDeadLetterViewer;
import dk.helitrack.adapter.out.messaging.SurveillanceRawKafkaProducer;
import dk.helitrack.adapter.out.messaging.proto.v1.DataProvenance;
import dk.helitrack.adapter.out.messaging.proto.v1.ReportQuality;
import dk.helitrack.adapter.out.messaging.proto.v1.SurveillanceRawEvent;
import dk.helitrack.adapter.out.messaging.proto.v1.SurveillanceSource;
import dk.helitrack.adapter.out.messaging.proto.v1.Wgs84Position;
import dk.helitrack.application.surveillance.DeadLetterRecord;
import dk.helitrack.application.surveillance.DeadLetterViewer;
import dk.helitrack.application.surveillance.PositionReportBatchStore;
import dk.helitrack.domain.model.AltitudeUnit;
import dk.helitrack.domain.model.Callsign;
import dk.helitrack.domain.model.GeometricAltitude;
import dk.helitrack.domain.model.GroundSpeed;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.PressureAltitude;
import dk.helitrack.domain.model.SpeedUnit;
import dk.helitrack.domain.model.Squawk;
import dk.helitrack.domain.model.TrueTrack;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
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
 * End-to-end Testcontainers proof for Sub-Task 2.1.4 and requirement {@code HT-EVT-03}:
 *
 * <blockquote>
 * "The system shall isolate a malformed event without stopping the stream."
 * </blockquote>
 *
 * <p>Verifies that malformed Protobuf bytes and domain-invalid events reach {@code
 * surveillance.raw.dlt} within 5 s with diagnostic headers after bounded retries, while all
 * surrounding valid helicopter reports keep flowing into PostGIS, and that {@link
 * KafkaDeadLetterViewer} and {@link DeadLetterController} expose the isolated records cleanly.
 */
@Testcontainers
@SpringBootTest(properties = {"spring.config.import="})
class KafkaPoisonMessageDeadLetterTest {

  private static final Logger log = LoggerFactory.getLogger(KafkaPoisonMessageDeadLetterTest.class);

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
  static void createTopics() throws Exception {
    Properties adminProps = new Properties();
    adminProps.put(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
    try (AdminClient admin = AdminClient.create(adminProps)) {
      admin
          .createTopics(
              List.of(
                  HeliTrackTopics.surveillanceRawTopic(HeliTrackTopics.DEFAULT_PARTITIONS, (short) 1),
                  HeliTrackTopics.surveillanceRawDltTopic(
                      HeliTrackTopics.DEFAULT_PARTITIONS, (short) 1)))
          .all()
          .get(20, TimeUnit.SECONDS);
    }
  }

  @BeforeEach
  void cleanTables() {
    jdbcTemplate.update("DELETE FROM helitrack.position_report");
  }

  @Test
  @Tag("HT-EVT-03")
  @DisplayName(
      "HT-EVT-03: Malformed events reach surveillance.raw.dlt within 5 s with reason headers while valid traffic keeps flowing")
  void malformedEventsReachDltWithinFiveSecondsWhileValidStreamFlows() throws Exception {
    Instant t0 = Instant.parse("2026-12-30T11:00:00Z");

    // 1. Produce 5 valid reports, then 2 poison messages, then 5 more valid reports.
    try (SurveillanceRawKafkaProducer validProducer =
            new SurveillanceRawKafkaProducer(KAFKA.getBootstrapServers());
        KafkaProducer<String, byte[]> rawProducer =
            new KafkaProducer<>(
                SurveillanceRawKafkaProducer.idempotentProducerProperties(
                    KAFKA.getBootstrapServers()))) {

      for (int i = 0; i < 5; i++) {
        validProducer.publish(validReport("458801", t0.plusSeconds(i * 2L))).get(10, TimeUnit.SECONDS);
      }

      // Poison #1: corrupt unparseable Protobuf wire bytes.
      byte[] corruptBytes = new byte[] {(byte) 0xFF, (byte) 0xFE, (byte) 0xFD, 0x00, 0x7F};
      rawProducer
          .send(new ProducerRecord<>(HeliTrackTopics.SURVEILLANCE_RAW, "458899", corruptBytes))
          .get(10, TimeUnit.SECONDS);

      // Poison #2: valid Protobuf envelope with domain-invalid ICAO24 ("ZZZZZZ").
      byte[] invalidDomainBytes =
          SurveillanceRawEvent.newBuilder()
              .setSchemaVersion("1.0")
              .setIcao24("ZZZZZZ")
              .setTimeOfApplicabilityEpochMs(t0.plusSeconds(20).toEpochMilli())
              .setTimeOfReceiptEpochMs(t0.plusSeconds(20).plusMillis(100).toEpochMilli())
              .setSource(
                  SurveillanceSource.newBuilder()
                      .setSourceId("sim-poison-test")
                      .setProvenance(DataProvenance.DATA_PROVENANCE_SIMULATED)
                      .build())
              .setPosition(
                  Wgs84Position.newBuilder().setLatitudeDeg(55.6).setLongitudeDeg(12.6).build())
              .setQuality(ReportQuality.newBuilder().setOnGround(false).build())
              .build()
              .toByteArray();
      rawProducer
          .send(new ProducerRecord<>(HeliTrackTopics.SURVEILLANCE_RAW, "ZZZZZZ", invalidDomainBytes))
          .get(10, TimeUnit.SECONDS);

      for (int i = 5; i < 10; i++) {
        validProducer.publish(validReport("458802", t0.plusSeconds(i * 2L))).get(10, TimeUnit.SECONDS);
      }
      rawProducer.flush();
    }

    // 2. Consume with bounded retries (3 attempts, 50 ms backoff) and DLT publisher, measuring time.
    RetryPolicy policy = new RetryPolicy(3, Duration.ofMillis(50));
    int totalPersisted = 0;
    int totalDeadLettered = 0;
    long startNanos = System.nanoTime();

    try (DeadLetterPublisher dltPublisher = new DeadLetterPublisher(KAFKA.getBootstrapServers());
        SurveillanceRawBatchConsumer consumer =
            new SurveillanceRawBatchConsumer(
                KAFKA.getBootstrapServers(),
                "ht-evt-03-poison-group",
                "consumer-poison-test",
                20,
                batchStore,
                dltPublisher,
                policy)) {
      consumer.subscribe();
      long deadline = startNanos + TimeUnit.SECONDS.toNanos(10);
      while (System.nanoTime() < deadline && (totalPersisted < 10 || totalDeadLettered < 2)) {
        BatchProcessResult result = consumer.pollAndProcessOnce(Duration.ofMillis(200));
        totalPersisted += result.persisted().inserted();
        totalDeadLettered += result.deadLettered();
      }
    }

    long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
    log.info(
        "HT-EVT-03 poison isolation: persistedValid={}, deadLettered={}, elapsedMs={}",
        totalPersisted,
        totalDeadLettered,
        elapsedMs);

    // 3. Assert HT-EVT-03: poison isolated within 5 s AND all 10 valid reports stored in PostGIS.
    assertThat(totalPersisted).isEqualTo(10);
    assertThat(totalDeadLettered).isEqualTo(2);
    assertThat(elapsedMs)
        .as("Malformed events must reach the dead-letter topic within 5,000 ms (HT-EVT-03)")
        .isLessThanOrEqualTo(5_000L);

    Integer storedRows =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM helitrack.position_report WHERE source_id = 'sim-poison-test'",
            Integer.class);
    assertThat(storedRows).isEqualTo(10);

    // 4. Verify the read-only DLT viewer and REST controller surface both records with headers.
    DeadLetterViewer viewer = new KafkaDeadLetterViewer(KAFKA.getBootstrapServers());
    List<DeadLetterRecord> dltRecords = viewer.recent(20);
    assertThat(dltRecords).hasSize(2);
    assertThat(dltRecords)
        .allSatisfy(
            rec -> {
              assertThat(rec.originalTopic()).isEqualTo(HeliTrackTopics.SURVEILLANCE_RAW);
              assertThat(rec.attempts()).isEqualTo(3);
              assertThat(rec.failedAt()).isNotNull();
              assertThat(rec.payloadSizeBytes()).isPositive();
              assertThat(rec.payloadHexPreview()).isNotBlank();
            });
    assertThat(dltRecords)
        .extracting(DeadLetterRecord::reason)
        .anyMatch(r -> r.contains("PROTOBUF_DESERIALIZATION_ERROR"))
        .anyMatch(r -> r.contains("DOMAIN_VALIDATION_ERROR[INVALID_ICAO24]"));

    DeadLetterController controller =
        new DeadLetterController(
            new ObjectProvider<>() {
              @Override
              public DeadLetterViewer getIfAvailable() {
                return viewer;
              }
            });
    DeadLetterController.DeadLetterListResponse response = controller.listRecent(50);
    assertThat(response.kafkaEnabled()).isTrue();
    assertThat(response.count()).isEqualTo(2);
    assertThat(response.items()).hasSize(2);
  }

  private static PositionReport validReport(String icao24, Instant toa) {
    return new PositionReport(
        Icao24.of(icao24),
        toa,
        toa.plusMillis(150),
        dk.helitrack.domain.model.SurveillanceSource.simulated("sim-poison-test"),
        new dk.helitrack.domain.model.Wgs84Position(55.5259, 8.5534),
        PressureAltitude.of(1500.0, AltitudeUnit.FEET),
        GeometricAltitude.aboveEllipsoid(1620.0, AltitudeUnit.FEET),
        Callsign.of("SIMH145A"),
        Squawk.of("7000"),
        GroundSpeed.of(128.0, SpeedUnit.KNOTS),
        TrueTrack.ofDegrees(276.0),
        null,
        dk.helitrack.domain.model.ReportQuality.of(8, 9, 3, false));
  }
}
