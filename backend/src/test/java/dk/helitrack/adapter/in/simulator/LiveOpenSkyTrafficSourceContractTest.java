package dk.helitrack.adapter.in.simulator;

import com.sun.net.httpserver.HttpServer;
import dk.helitrack.adapter.in.opensky.GeoBoundingBox;
import dk.helitrack.adapter.in.opensky.OpenSkyApiProperties;
import dk.helitrack.adapter.in.opensky.OpenSkyStateClient;
import dk.helitrack.adapter.in.opensky.OpenSkyStateVectorMapper;
import dk.helitrack.adapter.in.opensky.OpenSkyTokenProvider;
import dk.helitrack.adapter.in.opensky.RestClientOpenSkyStateClient;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.RejectionCounter;
import dk.helitrack.domain.model.SurveillanceSource;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import org.springframework.web.client.RestClient;

/**
 * Runs {@link TrafficSourceContractTest} against the live OpenSky REST client talking to a
 * loopback server that replays a recorded Danish response (Sub-Task 1.4.3).
 */
class LiveOpenSkyTrafficSourceContractTest extends TrafficSourceContractTest {

  /** One second before the recorded reports were received; matches the fixture's own times. */
  private static final Instant FIXTURE_RECEIPT = Instant.ofEpochSecond(1_767_000_002L);

  private HttpServer server;

  @Override
  Instant startTime() {
    return FIXTURE_RECEIPT;
  }

  @Override
  OpenSkyStateClient createClient(MutableTestClock clock) throws Exception {
    byte[] body;
    try (InputStream in = getClass().getResourceAsStream("/opensky/denmark-states-sample.json")) {
      body = in.readAllBytes();
    }
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/api/states/all",
        exchange -> {
          exchange.getResponseHeaders().set("Content-Type", "application/json");
          exchange.sendResponseHeaders(200, body.length);
          try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
          } catch (IOException ignored) {
            // Client closed early; nothing to do in a test stub.
          }
        });
    server.start();

    URI baseUrl = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/api");
    OpenSkyApiProperties properties =
        new OpenSkyApiProperties(
            baseUrl,
            "opensky-live",
            true,
            GeoBoundingBox.DENMARK.minLatitude(),
            GeoBoundingBox.DENMARK.maxLatitude(),
            GeoBoundingBox.DENMARK.minLongitude(),
            GeoBoundingBox.DENMARK.maxLongitude(),
            Duration.ofSeconds(3),
            Duration.ofSeconds(5));
    OpenSkyTokenProvider tokens =
        new OpenSkyTokenProvider() {
          @Override
          public String getAccessToken() {
            return "contract-token";
          }

          @Override
          public void invalidate(String rejectedToken) {}
        };
    OpenSkyStateVectorMapper mapper =
        new OpenSkyStateVectorMapper(
            SurveillanceSource.live(properties.sourceId()),
            new RejectionCounter(),
            new SimpleMeterRegistry());
    return new RestClientOpenSkyStateClient(RestClient.create(), tokens, mapper, properties, clock);
  }

  @Override
  void warmUp(MutableTestClock clock) {
    // A recorded response is already complete; nothing to simulate.
  }

  @Override
  DataProvenance expectedProvenance() {
    return DataProvenance.LIVE;
  }

  @Override
  void shutDown() {
    if (server != null) {
      server.stop(0);
    }
  }
}
