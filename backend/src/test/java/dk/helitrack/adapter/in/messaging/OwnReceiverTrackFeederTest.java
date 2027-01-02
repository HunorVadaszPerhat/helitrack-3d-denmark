package dk.helitrack.adapter.in.messaging;

import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.adapter.out.messaging.EventPipelineMetrics;
import dk.helitrack.adapter.out.messaging.HeliTrackTopics;
import dk.helitrack.adapter.out.messaging.SurveillanceEventMapper;
import dk.helitrack.application.traffic.InMemoryTrackStore;
import dk.helitrack.application.traffic.TrackedAircraft;
import dk.helitrack.domain.classification.AircraftTypeTable;
import dk.helitrack.domain.classification.HelicopterClassifier;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.ReportQuality;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.release.ReleaseLabel;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Tests for what the own-receiver feeder lets into the live picture (Sub-Task 3.2.6). */
class OwnReceiverTrackFeederTest {

  private static final Instant NOW = Instant.parse("2027-01-01T12:00:00Z");

  private final InMemoryTrackStore store = new InMemoryTrackStore();
  private OwnReceiverTrackFeeder feeder;

  @BeforeEach
  void setUp() throws IOException {
    AircraftTypeTable types;
    try (var in = getClass().getResourceAsStream("/reference/icao-aircraft-types.csv")) {
      types = AircraftTypeTable.fromCsv(in);
    }
    feeder =
        new OwnReceiverTrackFeeder(
            store,
            new HelicopterClassifier(types),
            new EventPipelineMetrics(new SimpleMeterRegistry()),
            Clock.fixed(NOW, ZoneOffset.UTC),
            "Own-Receiver");
  }

  @Test
  @DisplayName("3.2.6: unreadable events, other sources, and replay never enter the live picture")
  void filtersEverythingButTheOwnReceiver() {
    feeder.onEvent(record(new byte[] {(byte) 0xFF, 0x01, 0x02}));
    feeder.onEvent(record(null));
    feeder.onEvent(event("458F02", SurveillanceSource.live("opensky-live"), NOW));
    feeder.onEvent(event("458F03", SurveillanceSource.replay("own-receiver"), NOW));
    assertThat(store.size()).isZero();

    feeder.onEvent(event("458F01", SurveillanceSource.live("own-receiver"), NOW));
    assertThat(store.size()).isEqualTo(1);
  }

  @Test
  @DisplayName("3.2.6: a receiver track is dropped after 5 minutes without touching other sources")
  void dropsLostReceiverTracksOnly() {
    Instant lost = NOW.minus(OwnReceiverTrackFeeder.DROP_AFTER).minusSeconds(1);
    store.upsert(report("458F02", SurveillanceSource.live("opensky-live"), lost), null);
    feeder.onEvent(event("458F01", SurveillanceSource.live("own-receiver"), lost));
    feeder.onEvent(event("458F03", SurveillanceSource.live("own-receiver"), NOW.minusSeconds(90)));

    feeder.dropLostTracks();

    assertThat(store.findAll(ReleaseLabel.RESTRICTED))
        .extracting((TrackedAircraft t) -> t.trackState().icao24().hex())
        .containsExactlyInAnyOrder("458F02", "458F03");
  }

  private static ConsumerRecord<String, byte[]> event(
      String icao24, SurveillanceSource source, Instant time) {
    return record(SurveillanceEventMapper.toProto(report(icao24, source, time)).toByteArray());
  }

  private static PositionReport report(String icao24, SurveillanceSource source, Instant time) {
    return new PositionReport(
        Icao24.of(icao24),
        time,
        time,
        source,
        Wgs84Position.of(55.5856, 12.1314),
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        ReportQuality.unknown(false));
  }

  private static ConsumerRecord<String, byte[]> record(byte[] value) {
    return new ConsumerRecord<>(HeliTrackTopics.SURVEILLANCE_RAW, 0, 0L, "458F01", value);
  }
}
