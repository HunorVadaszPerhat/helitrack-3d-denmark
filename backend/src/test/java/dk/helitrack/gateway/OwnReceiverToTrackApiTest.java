package dk.helitrack.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import dk.helitrack.adapter.in.messaging.OwnReceiverTrackFeeder;
import dk.helitrack.adapter.in.opensky.OpenSkyClassificationConfiguration;
import dk.helitrack.adapter.in.opensky.OpenSkyStateClient;
import dk.helitrack.adapter.in.web.IdentityConfiguration;
import dk.helitrack.adapter.in.web.TrafficApiConfiguration;
import dk.helitrack.adapter.out.messaging.EventPipelineMetrics;
import dk.helitrack.adapter.out.messaging.HeliTrackTopics;
import dk.helitrack.adapter.out.messaging.SurveillanceRawKafkaProducer;
import dk.helitrack.application.traffic.FakeIdentityLog;
import dk.helitrack.application.traffic.IdentityLog;
import dk.helitrack.application.traffic.TrackQuery;
import dk.helitrack.application.traffic.TrackQueryService;
import dk.helitrack.application.traffic.TrackQueryService.TrackSnapshot;
import dk.helitrack.domain.classification.AircraftClass;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.release.ReleaseLabel;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

/**
 * Proves the whole path of Sub-Task 3.2.6 except the radio itself: receiver TCP output, gateway
 * decoding, a real Kafka broker, the backend feeder, and the query behind {@code GET
 * /api/v1/tracks}, which the 3D globe polls.
 *
 * <p>Done when: Frames from your own antenna appear on the globe. That last step needs the antenna
 * and is a manual check, see {@code docs/runbooks/own-receiver.md}.
 */
@Testcontainers
class OwnReceiverToTrackApiTest {

  @Container static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.4.0");

  private final ApplicationContextRunner backend =
      new ApplicationContextRunner()
          .withInitializer(new ConfigDataApplicationContextInitializer())
          .withConfiguration(AutoConfigurations.of(KafkaAutoConfiguration.class))
          .withUserConfiguration(
              OwnReceiverTrackFeeder.class,
              TrafficApiConfiguration.class,
              IdentityConfiguration.class,
              OpenSkyClassificationConfiguration.class,
              EventPipelineMetrics.class)
          .withBean(Clock.class, Clock::systemUTC)
          .withBean(IdentityLog.class, FakeIdentityLog::new)
          .withBean(SimpleMeterRegistry.class)
          .withPropertyValues("spring.config.import=");

  @Test
  @DisplayName("3.2.6: the receiver is off by default, so nothing waits for Kafka")
  void receiverIsOffByDefault() {
    backend.run(context -> assertThat(context).doesNotHaveBean(OwnReceiverTrackFeeder.class));
  }

  @Test
  @Tag("HT-SUR-03")
  @DisplayName("3.2.6 / HT-SUR-03: receiver frames reach the track API with sensor name and no OpenSky client")
  void receiverFramesReachTheTrackApi() throws Exception {
    try (AdminClient admin =
        AdminClient.create(
            Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers()))) {
      admin.createTopics(List.of(HeliTrackTopics.surveillanceRawTopic(6, (short) 1))).all().get();
    }

    backend
        .withPropertyValues(
            "helitrack.receiver.enabled=true",
            "spring.kafka.bootstrap-servers=" + KAFKA.getBootstrapServers())
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context).doesNotHaveBean(OpenSkyStateClient.class);

              TrackSnapshot track = runGatewayUntilTracked(context.getBean(TrackQueryService.class));

              assertThat(track.icao24()).isEqualTo("458F01");
              assertThat(track.callsign()).isEqualTo("SIMRCV01");
              assertThat(track.aircraftClass()).isEqualTo(AircraftClass.HELICOPTER);
              assertThat(track.sourceId()).isEqualTo("own-receiver");
              assertThat(track.provenance()).isEqualTo(DataProvenance.SIMULATED);
              assertThat(track.latitude()).isCloseTo(55.594, within(0.01));
              assertThat(track.longitude()).isCloseTo(12.157, within(0.03));
              assertThat(track.pressureAltitudeFeet()).isEqualTo(1_500.0);
              assertThat(track.groundSpeedKnots()).isCloseTo(120.0, within(0.5));
            });
  }

  /** The fake receiver starts the flight again on every reconnect, so no event can be missed. */
  private static TrackSnapshot runGatewayUntilTracked(TrackQueryService tracks) throws Exception {
    TrackQuery everything = new TrackQuery(null, null, null, null, null, null, null);
    try (FakeReceiver receiver = new FakeReceiver(FakeReceiver.simulatedRoskildeFlight(), 5);
        SurveillanceRawKafkaProducer producer =
            new SurveillanceRawKafkaProducer(
                new KafkaProducer<>(
                    ReceiverGateway.producerProperties(KAFKA.getBootstrapServers())));
        AdsbReceiverClient client =
            new AdsbReceiverClient(
                receiver.address(),
                SurveillanceSource.simulated("own-receiver"),
                Duration.ofMillis(50),
                Clock.systemUTC(),
                r -> producer.publish(r.report(), r.emitterCategory()))) {
      Thread.ofVirtual().start(client);

      Instant deadline = Instant.now().plusSeconds(30);
      while (Instant.now().isBefore(deadline)) {
        List<TrackSnapshot> found = tracks.query(everything, ReleaseLabel.OPEN).tracks();
        if (!found.isEmpty()) {
          return found.getFirst();
        }
        Thread.sleep(100);
      }
      throw new AssertionError("No track within 30 s; gateway " + client.stats());
    }
  }
}
