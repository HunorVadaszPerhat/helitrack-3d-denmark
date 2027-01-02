package dk.helitrack.adapter.out.tactical;

import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.application.tactical.ExternalContact;
import dk.helitrack.application.tactical.ReleasePolicy;
import dk.helitrack.application.tactical.TacticalExchangeService;
import dk.helitrack.application.traffic.FakeIdentityLog;
import dk.helitrack.application.traffic.IdentityService;
import dk.helitrack.application.traffic.InMemoryTrackStore;
import dk.helitrack.application.traffic.TrackQueryService;
import dk.helitrack.domain.airpicture.Identity;
import dk.helitrack.domain.airpicture.IdentityRules;
import dk.helitrack.domain.model.AltitudeUnit;
import dk.helitrack.domain.model.Callsign;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.GeometricAltitude;
import dk.helitrack.domain.model.GroundSpeed;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.ReportQuality;
import dk.helitrack.domain.model.SpeedUnit;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.model.TrueTrack;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.release.ReleaseLabel;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.StringReader;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;
import org.xml.sax.InputSource;

/** Sub-Task 3.3.5, "done when": a TAK client shows the permitted tracks and nothing else. */
class CotServerTest {

  private static final Duration INTERVAL = Duration.ofMillis(20);

  private final Clock clock = Clock.systemUTC();
  private final InMemoryTrackStore store = new InMemoryTrackStore(clock);
  private final FakeIdentityLog log = new FakeIdentityLog();

  /** 458801 is a friend; what has a callsign is neutral; the rest is unknown. */
  private final IdentityService identities =
      new IdentityService(
          store, new IdentityRules(Set.of(Icao24.of("458801"))), log, clock);

  private final TacticalExchangeService exchange =
      new TacticalExchangeService(
          new TrackQueryService(store, identities, clock),
          new ReleasePolicy(
              DataProvenance.SIMULATED, Set.of(Identity.NEUTRAL), Set.of(Icao24.of("458803"))),
          true,
          clock);

  private CotServer server;

  @BeforeEach
  void start() throws IOException {
    server = new CotServer(exchange, clock, 0, INTERVAL);
  }

  @AfterEach
  void stop() throws IOException {
    server.close();
  }

  @Test
  @DisplayName("HT-RAP-03: a TAK client shows the permitted tracks and nothing else")
  void clientShowsPermittedTracksOnly() throws Exception {
    report("458801", "SIMFRND", SurveillanceSource.simulated("simulator"));
    report("458802", "SIM2", SurveillanceSource.simulated("simulator"));
    report("458803", "SIMHELD", SurveillanceSource.simulated("simulator"));
    report("458804", null, SurveillanceSource.simulated("simulator"));
    report("458805", "LIVE5", SurveillanceSource.live("receiver"));

    try (TakClient client = new TakClient(server.port())) {
      client.readEvents(5);
      assertThat(client.map).as("before the identity rules have run").isEmpty();

      identities.applyRules();
      client.readUntil(() -> !client.map.isEmpty());
      client.readEvents(5);
      assertThat(client.map).containsOnlyKeys("HeliTrack-SIMULATED-458802");

      Element event = client.map.get("HeliTrack-SIMULATED-458802");
      assertThat(event.getAttribute("type")).isEqualTo("a-n-A");
      assertThat(Instant.parse(event.getAttribute("stale"))).isAfter(clock.instant());
      Element point = child(event, "point");
      assertThat(Double.parseDouble(point.getAttribute("lat"))).isBetween(55.09, 55.11);
      assertThat(Double.parseDouble(point.getAttribute("hae"))).isEqualTo(304.8);
      assertThat(Double.parseDouble(child(event, "track").getAttribute("speed")))
          .isBetween(40.0, 60.0);
      assertThat(child(event, "remarks").getTextContent()).startsWith("SIMULATED.");
      assertThat(client.received.toString())
          .doesNotContain("458801", "458803", "458804", "458805", "SIMFRND", "SIMHELD", "LIVE5");
    }
  }

  @Test
  @DisplayName("HT-RAP-03: a track that is no longer permitted disappears from the client")
  void withdrawnTrackDisappears() throws Exception {
    report("458802", "SIM2", SurveillanceSource.simulated("simulator"));
    identities.applyRules();
    try (TakClient client = new TakClient(server.port())) {
      client.readUntil(() -> client.map.size() == 1);

      int number = store.findAll(ReleaseLabel.RESTRICTED).iterator().next().systemTrackNumber();
      identities.setByHand(
          number, "458802", Identity.SUSPECT, "Does not answer", "op-1");
      client.readUntil(client.map::isEmpty);
      client.readEvents(5);
      assertThat(client.map).isEmpty();
    }
  }

  @Test
  void receivedContactIsKeptButNeverBecomesATrackOrReachesOtherClients() throws Exception {
    try (TakClient sender = new TakClient(server.port());
        TakClient other = new TakClient(server.port())) {
      sender.send("<event>nonsense</event>");
      sender.send(CotReaderTest.EVENT);
      sender.readUntil(() -> !exchange.contacts().isEmpty());

      assertThat(exchange.contacts())
          .extracting(ExternalContact::callsign)
          .containsExactly("RØNNE 1");
      assertThat(exchange.clients()).hasSize(2);
      assertThat(store.findAll(ReleaseLabel.RESTRICTED)).isEmpty();
      other.readEvents(3);
      assertThat(other.received.toString()).doesNotContain("ANDROID-1");
    }
    waitFor(() -> exchange.clients().isEmpty());
  }

  @Test
  void onlyEightClientsAreServed() throws Exception {
    TakClient[] clients = new TakClient[CotServer.MAX_CLIENTS];
    for (int i = 0; i < clients.length; i++) {
      clients[i] = new TakClient(server.port());
      clients[i].readEvents(1);
    }
    try (Socket extra = new Socket(InetAddress.getLoopbackAddress(), server.port())) {
      extra.setSoTimeout(5_000);
      assertThat(extra.getInputStream().read()).as("closed at once").isEqualTo(-1);
    } finally {
      for (TakClient client : clients) {
        client.close();
      }
    }
  }

  private void report(String address, String callsign, SurveillanceSource source) {
    Instant now = clock.instant();
    store.upsert(
        new PositionReport(
            Icao24.of(address),
            now,
            now,
            source,
            // Far enough apart that each is a track of its own.
            Wgs84Position.of(55.1, 8 + Integer.parseInt(address.substring(5))),
            null,
            GeometricAltitude.aboveEllipsoid(1_000, AltitudeUnit.FEET),
            callsign == null ? null : Callsign.of(callsign),
            null,
            GroundSpeed.of(100, SpeedUnit.KNOTS),
            TrueTrack.ofDegrees(90),
            null,
            ReportQuality.unknown(false)),
        null);
  }

  private static Element child(Element event, String name) {
    return (Element) event.getElementsByTagName(name).item(0);
  }

  private static void waitFor(BooleanSupplier condition) throws InterruptedException {
    Instant deadline = Instant.now().plusSeconds(10);
    while (!condition.getAsBoolean()) {
      assertThat(Instant.now()).as("waited too long").isBefore(deadline);
      Thread.sleep(10);
    }
  }

  /** Keeps a map of objects as a TAK client does. It has a parser of its own on purpose. */
  private static final class TakClient implements AutoCloseable {

    private static final String PING =
        "<event version='2.0' uid='ping' type='t-x-c-t' how='m-g' time='2027-01-01T00:00:00Z'"
            + " start='2027-01-01T00:00:00Z' stale='2027-01-01T00:00:10Z'>"
            + "<point lat='0' lon='0' hae='0' ce='0' le='0'/></event>";

    private final Map<String, Element> map = new TreeMap<>();
    private final StringBuilder received = new StringBuilder();
    private final Socket socket;
    private final BufferedInputStream in;

    TakClient(int port) throws IOException {
      socket = new Socket(InetAddress.getLoopbackAddress(), port);
      socket.setSoTimeout(5_000);
      in = new BufferedInputStream(socket.getInputStream());
    }

    void send(String event) throws IOException {
      socket.getOutputStream().write(event.getBytes(StandardCharsets.UTF_8));
    }

    /** Reads until the server has answered that many pings, so it had that many chances to send. */
    void readEvents(int pongs) throws Exception {
      for (int i = 0; i < pongs; i++) {
        send(PING);
        while (!"t-x-c-t-r".equals(readEvent())) {
          // Keep reading.
        }
      }
    }

    void readUntil(BooleanSupplier condition) throws Exception {
      Instant deadline = Instant.now().plusSeconds(10);
      while (!condition.getAsBoolean()) {
        assertThat(Instant.now()).as("waited too long").isBefore(deadline);
        readEvents(1);
      }
    }

    private String readEvent() throws Exception {
      StringBuilder text = new StringBuilder();
      while (text.indexOf("</event>") < 0) {
        int next = in.read();
        assertThat(next).as("connection is open").isNotEqualTo(-1);
        text.append((char) next);
      }
      received.append(text);
      Element event =
          DocumentBuilderFactory.newInstance()
              .newDocumentBuilder()
              .parse(new InputSource(new StringReader(text.toString().strip())))
              .getDocumentElement();
      String type = event.getAttribute("type");
      if (type.startsWith("a-")) {
        map.put(event.getAttribute("uid"), event);
      } else if (type.equals("t-x-d-d")) {
        map.remove(child(event, "link").getAttribute("uid"));
      }
      return type;
    }

    @Override
    public void close() throws IOException {
      socket.close();
    }
  }
}
