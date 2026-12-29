package dk.helitrack.adapter.in.opensky;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dk.helitrack.domain.model.AltitudeReference;
import dk.helitrack.domain.model.AltitudeUnit;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.RejectionCause;
import dk.helitrack.domain.model.RejectionCounter;
import dk.helitrack.domain.model.SpeedUnit;
import dk.helitrack.domain.model.SurveillanceSource;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

/**
 * Verifies Sub-Task 1.3.2 (State-vector client): typed {@code /states/all} HTTP requests with the
 * 1-credit Danish bounding box, positional array mapping (including null altitudes, null/blank
 * callsigns, and on-ground aircraft), domain validation rejection counts (HT-DOM-01), altitude unit
 * and reference preservation (HT-DOM-02), and emergency squawk flagging (HT-ING-03).
 */
class OpenSkyStateClientTest {

  private static final Instant FIXED_RECEIPT_TIME = Instant.ofEpochSecond(1_767_000_002L);

  private HttpServer server;
  private SimpleMeterRegistry meterRegistry;
  private RejectionCounter rejectionCounter;
  private StubTokenProvider tokenProvider;
  private RestClientOpenSkyStateClient client;

  private final AtomicReference<String> lastQuery = new AtomicReference<>();
  private final AtomicReference<String> lastAuthHeader = new AtomicReference<>();
  private final AtomicReference<MockResponse> nextResponse = new AtomicReference<>();
  private final AtomicInteger requestCount = new AtomicInteger();

  @BeforeEach
  void setUp() throws IOException {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/api/states/all", this::handleStatesRequest);
    server.start();

    meterRegistry = new SimpleMeterRegistry();
    rejectionCounter = new RejectionCounter();
    tokenProvider = new StubTokenProvider("token-v1", "token-v2");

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

    OpenSkyStateVectorMapper mapper =
        new OpenSkyStateVectorMapper(
            SurveillanceSource.live(properties.sourceId()), rejectionCounter, meterRegistry);
    Clock fixedClock = Clock.fixed(FIXED_RECEIPT_TIME, ZoneOffset.UTC);

    client =
        new RestClientOpenSkyStateClient(
            RestClient.create(), tokenProvider, mapper, properties, fixedClock);
  }

  @AfterEach
  void tearDown() {
    server.stop(0);
  }

  @Test
  void danishBoundingBoxStaysWithinOneOpenSkyCredit() {
    assertThat(GeoBoundingBox.DENMARK.areaSquareDegrees()).isCloseTo(24.75, within(1e-9));
    assertThat(GeoBoundingBox.DENMARK.estimatedOpenSkyCredits()).isEqualTo(1);
  }

  @Test
  void mapsRecordedDanishSamplesWithNullAltitudeNullCallsignAndOnGroundCleanly() throws Exception {
    String fixtureJson = readClasspathResource("/opensky/denmark-states-sample.json");
    nextResponse.set(
        new MockResponse(
            200,
            fixtureJson,
            Map.of(RestClientOpenSkyStateClient.HEADER_RATE_LIMIT_REMAINING, "3412")));

    OpenSkyPollResult result = client.fetchStates();

    // Verify exact Danish bounding box query parameters and Bearer authorization header.
    assertThat(lastQuery.get()).isEqualTo("lamin=54.5&lomin=7.8&lamax=57.8&lomax=15.3&extended=1");
    assertThat(lastAuthHeader.get()).isEqualTo("Bearer token-v1");
    assertThat(result.snapshotTime()).isEqualTo(Instant.ofEpochSecond(1_767_000_000L));
    assertThat(result.receivedAt()).isEqualTo(FIXED_RECEIPT_TIME);
    assertThat(result.rateLimitRemaining()).hasValue(3412);
    assertThat(result.acceptedCount()).isEqualTo(5);
    assertThat(result.rejectedCount()).isZero();

    // 1. Airborne helicopter with full telemetry (index 5=lon, index 6=lat, units preserved).
    OpenSkyStateObservation rotorcraft = result.observations().get(0);
    PositionReport heli = rotorcraft.report();
    assertThat(heli.icao24().hex()).isEqualTo("4581A2");
    assertThat(heli.icao24().isDanishAllocation()).isTrue();
    assertThat(heli.callsign().value()).isEqualTo("OYHTR1");
    assertThat(heli.source().provenance()).isEqualTo(DataProvenance.LIVE);
    assertThat(heli.position().latitudeDegrees()).isCloseTo(55.5856, within(1e-6));
    assertThat(heli.position().longitudeDegrees()).isCloseTo(12.1314, within(1e-6));
    assertThat(heli.pressureAltitude().unit()).isEqualTo(AltitudeUnit.METRES);
    assertThat(heli.pressureAltitude().reference())
        .isEqualTo(AltitudeReference.STANDARD_PRESSURE_1013_25_HPA);
    assertThat(heli.pressureAltitude().inFeet()).isCloseTo(1_500.0, within(0.1));
    assertThat(heli.geometricAltitude().unit()).isEqualTo(AltitudeUnit.METRES);
    assertThat(heli.geometricAltitude().reference()).isEqualTo(AltitudeReference.WGS84_ELLIPSOID);
    assertThat(heli.geometricAltitude().inMetres()).isCloseTo(493.8, within(1e-6));
    assertThat(heli.groundSpeed().unit()).isEqualTo(SpeedUnit.METRES_PER_SECOND);
    assertThat(heli.groundSpeed().inKnots()).isCloseTo(120.0, within(0.1));
    assertThat(heli.trueTrack().inDegrees()).isCloseTo(275.4, within(1e-6));
    assertThat(heli.quality().onGround()).isFalse();
    assertThat(heli.quality().hasIntegrityMetrics()).isFalse();
    assertThat(rotorcraft.isReportedRotorcraft()).isTrue();
    assertThat(rotorcraft.positionSource()).isEqualTo(OpenSkyPositionSource.ADS_B);

    // 2. Airborne aircraft with null altitudes and null callsign maps cleanly.
    PositionReport nullAltAndCallsign = result.observations().get(1).report();
    assertThat(nullAltAndCallsign.icao24().hex()).isEqualTo("459B01");
    assertThat(nullAltAndCallsign.optionalCallsign()).isEmpty();
    assertThat(nullAltAndCallsign.optionalPressureAltitude()).isEmpty();
    assertThat(nullAltAndCallsign.optionalGeometricAltitude()).isEmpty();
    assertThat(nullAltAndCallsign.squawk().code()).isEqualTo("2000");

    // 3. Whitespace-only callsign and 17-element legacy vector (no category) map cleanly.
    OpenSkyStateObservation legacy17 = result.observations().get(2);
    assertThat(legacy17.report().icao24().hex()).isEqualTo("459B02");
    assertThat(legacy17.report().optionalCallsign()).isEmpty();
    assertThat(legacy17.emitterCategory()).isNull();

    // 4. Helicopter on the ground at Roskilde with null altitudes, null track, 0 m/s maps cleanly.
    PositionReport grounded = result.observations().get(3).report();
    assertThat(grounded.icao24().hex()).isEqualTo("4582F0");
    assertThat(grounded.callsign().value()).isEqualTo("OYHTR2");
    assertThat(grounded.quality().onGround()).isTrue();
    assertThat(grounded.optionalPressureAltitude()).isEmpty();
    assertThat(grounded.optionalGeometricAltitude()).isEmpty();
    assertThat(grounded.optionalTrueTrack()).isEmpty();
    assertThat(grounded.optionalSquawk()).isEmpty();
    assertThat(grounded.groundSpeed().inKnots()).isZero();

    // 5. Emergency squawk 7700 is flagged within the same poll cycle (HT-ING-03).
    assertThat(result.emergencySquawkObservations())
        .hasSize(1)
        .first()
        .satisfies(
            obs -> {
              assertThat(obs.report().icao24().hex()).isEqualTo("45A100");
              assertThat(obs.report().squawk().code()).isEqualTo("7700");
              assertThat(obs.specialPurposeIndicator()).isTrue();
            });
    assertThat(
            meterRegistry
                .get(OpenSkyStateVectorMapper.METRIC_EMERGENCY_SQUAWK)
                .tag("code", "7700")
                .counter()
                .count())
        .isEqualTo(1.0);
  }

  @Test
  void flagsAllThreeIcaoEmergencySquawksWithinOnePollCycle() {
    String payload =
        """
        {
          "time": 1767000000,
          "states": [
            ["458101","OYEMG1  ","Denmark",1766999999,1767000000,12.5,55.6,300.0,false,50.0,90.0,0.0,null,335.0,"7500",false,0,8],
            ["458102","OYEMG2  ","Denmark",1766999999,1767000000,12.4,55.7,300.0,false,50.0,90.0,0.0,null,335.0,"7600",false,0,8],
            ["458103","OYEMG3  ","Denmark",1766999999,1767000000,12.3,55.8,300.0,false,50.0,90.0,0.0,null,335.0,"7700",false,0,8],
            ["458104","OYNORM  ","Denmark",1766999999,1767000000,12.2,55.9,300.0,false,50.0,90.0,0.0,null,335.0,"7000",false,0,8]
          ]
        }
        """;
    nextResponse.set(new MockResponse(200, payload, Map.of()));

    OpenSkyPollResult result = client.fetchStates();

    assertThat(result.acceptedCount()).isEqualTo(4);
    assertThat(result.emergencySquawkObservations())
        .extracting(obs -> obs.report().squawk().code())
        .containsExactly("7500", "7600", "7700");

    assertThat(
            meterRegistry
                .get(OpenSkyStateVectorMapper.METRIC_EMERGENCY_SQUAWK)
                .tag("code", "7500")
                .counter()
                .count())
        .isEqualTo(1.0);
    assertThat(
            meterRegistry
                .get(OpenSkyStateVectorMapper.METRIC_EMERGENCY_SQUAWK)
                .tag("code", "7600")
                .counter()
                .count())
        .isEqualTo(1.0);
    assertThat(
            meterRegistry
                .get(OpenSkyStateVectorMapper.METRIC_EMERGENCY_SQUAWK)
                .tag("code", "7700")
                .counter()
                .count())
        .isEqualTo(1.0);
  }

  @Test
  void isolatesAndCountsCorruptVectorsByCauseWithoutDiscardingHealthyAircraft() {
    // 1 healthy aircraft + 5 corrupt vectors (invalid ICAO24, squawk 7800, track 361, null lat, future timestamp).
    String payload =
        """
        {
          "time": 1767000000,
          "states": [
            ["4581a2","OYGOOD  ","Denmark",1766999998,1766999999,12.13,55.58,457.2,false,60.0,180.0,0.0,null,493.8,"4321",false,0,8],
            ["ZZZZZZ","OYBAD1  ","Denmark",1766999998,1766999999,12.13,55.58,457.2,false,60.0,180.0,0.0,null,493.8,"4321",false,0,8],
            ["4581a3","OYBAD2  ","Denmark",1766999998,1766999999,12.13,55.58,457.2,false,60.0,180.0,0.0,null,493.8,"7800",false,0,8],
            ["4581a4","OYBAD3  ","Denmark",1766999998,1766999999,12.13,55.58,457.2,false,60.0,361.0,0.0,null,493.8,"4321",false,0,8],
            ["4581a5","OYBAD4  ","Denmark",1766999998,1766999999,12.13,null,457.2,false,60.0,180.0,0.0,null,493.8,"4321",false,0,8],
            ["4581a6","OYBAD5  ","Denmark",1767000100,1767000100,12.13,55.58,457.2,false,60.0,180.0,0.0,null,493.8,"4321",false,0,8]
          ]
        }
        """;
    nextResponse.set(new MockResponse(200, payload, Map.of()));

    OpenSkyPollResult result = client.fetchStates();

    assertThat(result.acceptedCount()).isEqualTo(1);
    assertThat(result.observations().getFirst().report().icao24().hex()).isEqualTo("4581A2");
    assertThat(result.rejectedCount()).isEqualTo(5);
    assertThat(result.batchRejections())
        .containsEntry(RejectionCause.INVALID_ICAO24, 1L)
        .containsEntry(RejectionCause.INVALID_SQUAWK, 1L)
        .containsEntry(RejectionCause.INVALID_TRUE_TRACK, 1L)
        .containsEntry(RejectionCause.INVALID_POSITION, 1L)
        .containsEntry(RejectionCause.INVALID_TIMESTAMP, 1L);

    assertThat(rejectionCounter.total()).isEqualTo(5L);
    assertThat(
            meterRegistry
                .get(OpenSkyStateVectorMapper.METRIC_STATES_REJECTED)
                .tag("cause", RejectionCause.INVALID_SQUAWK.name())
                .counter()
                .count())
        .isEqualTo(1.0);
  }

  @Test
  void handlesNullStatesArrayWhenAirspaceIsEmpty() {
    nextResponse.set(new MockResponse(200, "{\"time\":1767000000,\"states\":null}", Map.of()));

    OpenSkyPollResult result = client.fetchStates();

    assertThat(result.acceptedCount()).isZero();
    assertThat(result.rejectedCount()).isZero();
    assertThat(result.snapshotTime()).isEqualTo(Instant.ofEpochSecond(1_767_000_000L));
  }

  @Test
  void invalidatesStaleTokenAndRetriesOnceOnUnexpected401() {
    // Server rejects token-v1 with 401, then accepts token-v2 with 200.
    nextResponse.set(
        new MockResponse(
            200,
            "{\"time\":1767000000,\"states\":null}",
            Map.of(),
            "token-v2"));

    OpenSkyPollResult result = client.fetchStates();

    assertThat(result.acceptedCount()).isZero();
    assertThat(requestCount.get()).isEqualTo(2);
    assertThat(tokenProvider.invalidatedTokens).containsExactly("token-v1");
    assertThat(lastAuthHeader.get()).isEqualTo("Bearer token-v2");
  }

  @Test
  void translatesHttp429IntoOpenSkyRateLimitExceptionWithRetryAfterDuration() {
    nextResponse.set(
        new MockResponse(
            429,
            "{\"message\":\"Too Many Requests\"}",
            Map.of(RestClientOpenSkyStateClient.HEADER_RATE_LIMIT_RETRY_AFTER, "180")));

    assertThatThrownBy(() -> client.fetchStates())
        .isInstanceOf(OpenSkyRateLimitException.class)
        .satisfies(
            ex -> {
              OpenSkyRateLimitException rateLimitEx = (OpenSkyRateLimitException) ex;
              assertThat(rateLimitEx.httpStatus()).isEqualTo(429);
              assertThat(rateLimitEx.retryAfter()).hasValue(Duration.ofSeconds(180));
            });
  }

  private void handleStatesRequest(HttpExchange exchange) throws IOException {
    requestCount.incrementAndGet();
    lastQuery.set(exchange.getRequestURI().getRawQuery());
    String auth = exchange.getRequestHeaders().getFirst("Authorization");
    lastAuthHeader.set(auth);

    MockResponse response = nextResponse.get();
    int status = response.status();
    String body = response.body();
    if (response.requiredToken() != null && !("Bearer " + response.requiredToken()).equals(auth)) {
      status = 401;
      body = "{\"error\":\"unauthorized\"}";
    } else {
      response.headers().forEach((k, v) -> exchange.getResponseHeaders().set(k, v));
    }

    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", "application/json");
    exchange.sendResponseHeaders(status, bytes.length);
    try (OutputStream out = exchange.getResponseBody()) {
      out.write(bytes);
    }
  }

  private static String readClasspathResource(String path) throws IOException {
    try (InputStream in = OpenSkyStateClientTest.class.getResourceAsStream(path)) {
      assertThat(in).as("Classpath test fixture %s", path).isNotNull();
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  private record MockResponse(
      int status, String body, Map<String, String> headers, String requiredToken) {
    private MockResponse(int status, String body, Map<String, String> headers) {
      this(status, body, headers, null);
    }
  }

  private static final class StubTokenProvider implements OpenSkyTokenProvider {
    private final List<String> sequence;
    private final List<String> invalidatedTokens = new ArrayList<>();
    private int index = 0;

    private StubTokenProvider(String... tokens) {
      this.sequence = List.of(tokens);
    }

    @Override
    public String getAccessToken() {
      return sequence.get(Math.min(index, sequence.size() - 1));
    }

    @Override
    public void invalidate(String rejectedToken) {
      invalidatedTokens.add(rejectedToken);
      index++;
    }
  }
}
