package dk.helitrack.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.surveillance.AdsbTrackAssembler.AssembledReport;
import dk.helitrack.gateway.AdsbReceiverClient.Stats;
import java.io.ByteArrayInputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Tests for reading your own receiver over TCP (Sub-Task 3.2.6). */
class AdsbReceiverClientTest {

  private static final String GOLDEN_EVEN = "*8D40621D58C382D690C8AC2863A7;";
  private static final String GOLDEN_ODD = "*8D40621D58C386435CC412692AD6;";

  @Test
  @Tag("HT-SUR-01")
  @Tag("HT-SUR-02")
  @DisplayName(
      "HT-SUR-01 / HT-SUR-02: bad parity and hostile lines are counted and skipped, good frames still decode")
  void survivesHostileInputAndRejectsBadParity() throws Exception {
    List<String> lines =
        List.of(
            "*0000;", // heartbeat
            "*5D458F01A1B2C3;", // short Mode S reply
            GOLDEN_ODD,
            "*8D40621D58C382D690C8AC2863A6;", // last bit flipped
            "", // empty line
            "hello",
            "*;",
            "*8D40;;",
            "*8D40621D58C382D690C8AC2863ZZ;",
            "@0123;",
            "*" + "8D".repeat(50_000) + ";", // far too long
            "\u0000\u00ff\u00fe",
            "*8D458F0198106907B00400F67B1D;", // good parity, velocity subtype that does not exist
            "*8D000000580D410E9C395EDB2992;", // good parity, reserved address 000000
            "@0123456789AB" + GOLDEN_EVEN.substring(1)); // same frame with a receiver timestamp

    BlockingQueue<AssembledReport> reports = new LinkedBlockingQueue<>();
    try (FakeReceiver receiver = new FakeReceiver(lines, 0);
        // The long delay keeps the client from connecting a second time within this test.
        AdsbReceiverClient client = client(receiver, Duration.ofMinutes(1), reports)) {
      Thread thread = Thread.ofVirtual().start(client);

      AssembledReport report = reports.poll(10, TimeUnit.SECONDS);

      assertThat(report).isNotNull();
      assertThat(report.report().icao24().hex()).isEqualTo("40621D");
      assertThat(client.stats())
          .isEqualTo(
              new Stats(
                  14, // every non-empty line
                  2, // heartbeat and short reply
                  1, // flipped bit
                  8, // six broken lines, binary noise, and the impossible velocity subtype
                  1, // address 000000
                  1));
      thread.interrupt();
    }
  }

  @Test
  @Tag("HT-SUR-02")
  @DisplayName("HT-SUR-02 / 3.2.6: the client reconnects after the receiver drops the connection")
  void reconnectsAfterConnectionLoss() throws Exception {
    BlockingQueue<AssembledReport> reports = new LinkedBlockingQueue<>();
    // The fake receiver hangs up after these two lines, so each report needs its own connection.
    try (FakeReceiver receiver = new FakeReceiver(List.of(GOLDEN_ODD, GOLDEN_EVEN), 0);
        AdsbReceiverClient client = client(receiver, Duration.ofMillis(20), reports)) {
      Thread thread = Thread.ofVirtual().start(client);
      for (int i = 0; i < 4; i++) {
        assertThat(reports.poll(10, TimeUnit.SECONDS)).isNotNull();
      }
      client.close();
      assertThat(thread.join(Duration.ofSeconds(5))).isTrue();
    }
  }

  @Test
  @Tag("HT-SUR-02")
  @DisplayName("HT-SUR-02: a line without end never holds more than the line limit in memory")
  void lineLengthIsBounded() throws Exception {
    byte[] endless = "A".repeat(1_000_000).getBytes(StandardCharsets.US_ASCII);
    String line = new AvrFrameReader(new ByteArrayInputStream(endless)).readLine();
    assertThat(line).hasSize(AvrFrameReader.MAX_LINE_LENGTH);
    assertThat(AvrFrameReader.parse(line)).isEmpty();
  }

  @Test
  @DisplayName("3.2.6: settings default to a LIVE local receiver; generated frames can be marked SIMULATED")
  void settingsComeFromTheEnvironment() {
    ReceiverGateway.Settings defaults = ReceiverGateway.Settings.from(Map.of("KAFKA_PORT", "9093"));
    assertThat(defaults.receiver().getHostString()).isEqualTo("127.0.0.1");
    assertThat(defaults.receiver().getPort()).isEqualTo(30002);
    assertThat(defaults.source()).isEqualTo(SurveillanceSource.live("own-receiver"));
    assertThat(defaults.bootstrapServers()).isEqualTo("127.0.0.1:9093");

    ReceiverGateway.Settings bench =
        ReceiverGateway.Settings.from(
            Map.of(
                "HELITRACK_RECEIVER_HOST", "raspberrypi.local",
                "HELITRACK_RECEIVER_PORT", "31002",
                "HELITRACK_RECEIVER_SIMULATED", "true",
                "KAFKA_BOOTSTRAP_SERVERS", "kafka:29092"));
    assertThat(bench.receiver())
        .isEqualTo(InetSocketAddress.createUnresolved("raspberrypi.local", 31002));
    assertThat(bench.source().provenance()).isEqualTo(DataProvenance.SIMULATED);
    assertThat(bench.bootstrapServers()).isEqualTo("kafka:29092");
  }

  private static AdsbReceiverClient client(
      FakeReceiver receiver, Duration reconnectDelay, BlockingQueue<AssembledReport> reports) {
    return new AdsbReceiverClient(
        receiver.address(),
        SurveillanceSource.live("own-receiver"),
        reconnectDelay,
        Clock.systemUTC(),
        reports::add);
  }
}
