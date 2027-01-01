package dk.helitrack.gateway;

import ch.qos.logback.classic.Level;
import dk.helitrack.adapter.out.messaging.SurveillanceRawKafkaProducer;
import dk.helitrack.domain.model.SurveillanceSource;
import java.net.InetSocketAddress;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.atomic.LongAdder;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs the gateway in receiver mode: your own antenna in, {@code surveillance.raw} events out
 * (Sub-Task 3.2.6). No OpenSky call is made, so it costs no credits.
 */
final class ReceiverGateway {

  private static final Duration STATS_INTERVAL = Duration.ofSeconds(60);

  private static final Logger log = LoggerFactory.getLogger(ReceiverGateway.class);

  private ReceiverGateway() {}

  /** Settings read from environment variables; they are documented in {@code .env.example}. */
  record Settings(InetSocketAddress receiver, SurveillanceSource source, String bootstrapServers) {

    static final String DEFAULT_SOURCE_ID = "own-receiver";

    Settings {
      Objects.requireNonNull(receiver, "receiver must not be null");
      Objects.requireNonNull(source, "source must not be null");
      Objects.requireNonNull(bootstrapServers, "bootstrapServers must not be null");
    }

    static Settings from(Map<String, String> env) {
      String sourceId = valueOf(env, "HELITRACK_RECEIVER_SOURCE_ID", DEFAULT_SOURCE_ID);
      // Recorded or generated frames must never carry the LIVE mark (Design Rule 3, HT-SIM-02).
      boolean simulated =
          Boolean.parseBoolean(valueOf(env, "HELITRACK_RECEIVER_SIMULATED", "false"));
      return new Settings(
          InetSocketAddress.createUnresolved(
              valueOf(env, "HELITRACK_RECEIVER_HOST", "127.0.0.1"),
              Integer.parseInt(valueOf(env, "HELITRACK_RECEIVER_PORT", "30002"))),
          simulated ? SurveillanceSource.simulated(sourceId) : SurveillanceSource.live(sourceId),
          valueOf(
              env,
              "KAFKA_BOOTSTRAP_SERVERS",
              "127.0.0.1:" + valueOf(env, "KAFKA_PORT", "9092")));
    }

    private static String valueOf(Map<String, String> env, String name, String defaultValue) {
      String value = env.get(name);
      return value == null || value.isBlank() ? defaultValue : value.trim();
    }
  }

  /**
   * Producer settings for a live radio source. {@code send()} must never wait: while it did, new
   * frames would queue in the socket and later be stamped with a receipt time that is too recent,
   * so an old position would look fresh. With Kafka away, reports are dropped and counted instead.
   */
  static Properties producerProperties(String bootstrapServers) {
    Properties props = SurveillanceRawKafkaProducer.idempotentProducerProperties(bootstrapServers);
    props.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, "0");
    return props;
  }

  static void run(Map<String, String> env) {
    // Outside Spring Boot, Logback starts at DEBUG, which the Kafka client would flood.
    ((ch.qos.logback.classic.Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME))
        .setLevel(Level.INFO);

    Settings settings = Settings.from(env);
    LongAdder published = new LongAdder();
    LongAdder publishFailed = new LongAdder();

    try (SurveillanceRawKafkaProducer producer =
            new SurveillanceRawKafkaProducer(
                new KafkaProducer<>(producerProperties(settings.bootstrapServers())));
        AdsbReceiverClient client =
            new AdsbReceiverClient(
                settings.receiver(),
                settings.source(),
                Clock.systemUTC(),
                assembled ->
                    producer
                        .publish(assembled.report(), assembled.emitterCategory())
                        .whenComplete(
                            (metadata, failure) ->
                                (failure == null ? published : publishFailed).increment()))) {
      log.info(
          "Receiver gateway started: receiver={}, source={}, kafka={}",
          settings.receiver(),
          settings.source(),
          settings.bootstrapServers());
      Thread.ofVirtual().name("receiver-stats").start(() -> logStats(client, published, publishFailed));
      client.run();
    }
  }

  private static void logStats(
      AdsbReceiverClient client, LongAdder published, LongAdder publishFailed) {
    try {
      while (true) {
        Thread.sleep(STATS_INTERVAL);
        log.info(
            "Receiver totals: {}, published={}, publishFailed={}",
            client.stats(),
            published.sum(),
            publishFailed.sum());
      }
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
    }
  }
}
