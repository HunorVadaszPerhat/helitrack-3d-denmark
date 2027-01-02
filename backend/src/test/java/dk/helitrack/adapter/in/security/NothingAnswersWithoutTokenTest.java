package dk.helitrack.adapter.in.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jwt.JWTClaimsSet;
import dk.helitrack.application.live.AirspaceRegion;
import jakarta.servlet.ServletContext;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.net.http.WebSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.messaging.simp.annotation.support.SimpAnnotationMethodMessageHandler;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.handler.SimpleUrlHandlerMapping;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.RequestMappingInfoHandlerMapping;
import org.springframework.web.socket.server.support.WebSocketHttpRequestHandler;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.yaml.snakeyaml.Yaml;

/**
 * Scans the running server for anything that answers without a valid token (Sub-Task 3.6.1, {@code
 * HT-SEC-01}). It asks Spring what there is, so an endpoint that is added later is scanned too.
 */
@Testcontainers
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = {"spring.config.import=", "helitrack.simulator.feeder.enabled=false"})
class NothingAnswersWithoutTokenTest {

  private static final DockerImageName POSTGIS_IMAGE =
      DockerImageName.parse("postgis/postgis:17-3.7").asCompatibleSubstituteFor("postgres");

  @Container
  static final PostgreSQLContainer POSTGRES =
      new PostgreSQLContainer(POSTGIS_IMAGE)
          .withDatabaseName("helitrack")
          .withUsername("helitrack_owner")
          .withPassword("testcontainers-ephemeral-only");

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
    TestSignIn.register(registry);
  }

  private record Endpoint(String method, String path) {}

  private static final Pattern VARIABLE = Pattern.compile("\\{[^/]+}");

  @LocalServerPort private int port;
  @Autowired private List<HandlerMapping> mappings;
  @Autowired private FilterChainProxy filters;
  @Autowired private ServletContext servletContext;
  @Autowired private SimpAnnotationMethodMessageHandler messageHandler;

  private final HttpClient client = HttpClient.newHttpClient();

  @Test
  @DisplayName("3.6.1, HT-SEC-01: no endpoint answers without a valid token")
  void everyEndpoint() throws Exception {
    Set<Endpoint> endpoints = endpoints();
    Set<Endpoint> open =
        Set.of(
            new Endpoint("GET", "/actuator/health/liveness"),
            new Endpoint("GET", "/actuator/health/readiness"));
    assertThat(endpoints).hasSizeGreaterThan(50);

    List<String> answered = new ArrayList<>();
    for (Map.Entry<String, String> credentials : notValid().entrySet()) {
      for (Endpoint endpoint : endpoints) {
        HttpResponse<String> response = send(endpoint, credentials.getValue());
        if (open.contains(endpoint)) {
          continue;
        }
        if (response.statusCode() != 401
            || !response.headers().firstValue("WWW-Authenticate").orElse("").startsWith("Bearer")
            || !(endpoint.method().equals("HEAD")
                || response.body().contains("\"errorCode\":\"HT_NOT_SIGNED_IN\""))) {
          answered.add(credentials.getKey() + ": " + endpoint + " " + response.statusCode());
        }
      }
    }
    assertThat(answered).isEmpty();

    // The scan means something only if the same requests get through with a token.
    List<String> refused = new ArrayList<>();
    for (Endpoint endpoint : endpoints) {
      int status = send(endpoint, "Bearer " + TestSignIn.token()).statusCode();
      if (status == 401 || status == 403) {
        refused.add(endpoint + " " + status);
      }
    }
    assertThat(refused).isEmpty();
  }

  @Test
  @DisplayName("Nothing new can answer before the rule is asked")
  void everyFilter() {
    // A filter or a servlet can have addresses that no mapping shows. If this list changes, for
    // example with a new version of Spring, find out what the new one answers before you add it.
    assertThat(filters.getFilterChains()).hasSize(1);
    assertThat(filters.getFilterChains().getFirst().getFilters())
        .extracting(filter -> filter.getClass().getSimpleName())
        .containsExactly(
            "DisableEncodeUrlFilter",
            "WebAsyncManagerIntegrationFilter",
            "SecurityContextHolderFilter",
            "HeaderWriterFilter",
            "BearerTokenAuthenticationFilter",
            "RequestCacheAwareFilter",
            "SecurityContextHolderAwareRequestFilter",
            "AnonymousAuthenticationFilter",
            "SessionManagementFilter",
            "ExceptionTranslationFilter",
            "AuthorizationFilter");
    assertThat(servletContext.getFilterRegistrations().keySet())
        .containsExactlyInAnyOrder(
            "characterEncodingFilter",
            "formContentFilter",
            "requestContextFilter",
            "springSecurityFilterChain",
            "webMvcObservationFilter",
            "Tomcat WebSocket (JSR356) Filter");
    assertThat(servletContext.getServletRegistrations().keySet())
        .containsExactlyInAnyOrder("dispatcherServlet");
  }

  @Test
  @DisplayName("The two open addresses say up or down, and nothing else")
  void healthOfParts() throws Exception {
    for (String path : SecurityConfiguration.WITHOUT_TOKEN) {
      Endpoint endpoint = new Endpoint("GET", path);
      assertThat(send(endpoint, null).body()).isEqualTo("{\"status\":\"UP\"}");
      assertThat(send(new Endpoint("POST", path), null).statusCode()).isEqualTo(401);
    }
    Endpoint readiness = new Endpoint("GET", "/actuator/health/readiness");
    assertThat(send(readiness, "Bearer " + TestSignIn.token()).body()).contains("PostgreSQL");
  }

  @Test
  @DisplayName("A token in the address is not accepted, because addresses are written into logs")
  void tokenInAddress() throws Exception {
    Endpoint endpoint =
        new Endpoint("GET", "/api/v1/tracks?access_token=" + TestSignIn.token());
    assertThat(send(endpoint, null).statusCode()).isEqualTo(401);
  }

  @Test
  @DisplayName("If the sign-in service is away, the answer says so and is still a refusal")
  void signInServiceAway() throws Exception {
    TestSignIn.away = true;
    try {
      HttpResponse<String> response =
          send(
              new Endpoint("GET", "/api/v1/tracks"), "Bearer " + TestSignIn.tokenWithUnknownKey());
      assertThat(response.statusCode()).isEqualTo(503);
      assertThat(response.body()).contains("HT_SIGN_IN_UNAVAILABLE");
    } finally {
      TestSignIn.away = false;
    }
  }

  @Test
  @DisplayName("3.6.1, HT-SEC-01: no WebSocket destination answers without a valid token")
  void everyDestination() throws Exception {
    assertThat(webSocketEndpoints()).containsExactly("/ws/airspace");
    List<String> destinations = destinations();
    assertThat(destinations).hasSize(3 * AirspaceRegion.values().length);

    for (String destination : destinations) {
      // Without signing in first
      try (RawStomp stomp = new RawStomp()) {
        stomp.subscribe(destination);
        assertThat(stomp.untilClosed()).as(destination).noneMatch(this::isAnswer);
      }
    }
    for (Map.Entry<String, String> credentials : notValid().entrySet()) {
      try (RawStomp stomp = new RawStomp()) {
        stomp.connect(credentials.getValue());
        destinations.forEach(stomp::subscribe);
        assertThat(stomp.untilClosed()).as(credentials.getKey()).noneMatch(this::isAnswer);
      }
    }
  }

  @Test
  @DisplayName("With a token: only the known destinations, and no message to the other clients")
  void onlyKnownDestinations() throws Exception {
    for (String destination :
        List.of(
            "/topic/**",
            "/topic/airspace.*",
            "/topic/airspace.{region}",
            "/topic/other",
            "/app/airspace.mars/snapshot",
            "/app/airspace.denmark/resume.-1",
            "/user/queue/x")) {
      try (RawStomp stomp = new RawStomp()) {
        stomp.connect("Bearer " + TestSignIn.token());
        stomp.next("CONNECTED");
        stomp.subscribe(destination);
        assertThat(stomp.untilClosed())
            .as(destination)
            .noneMatch(frame -> frame.startsWith("MESSAGE"));
      }
    }
    try (RawStomp victim = new RawStomp();
        RawStomp attacker = new RawStomp()) {
      victim.connect("Bearer " + TestSignIn.token());
      victim.subscribe("/topic/airspace.denmark");
      victim.subscribe("/app/airspace.denmark/snapshot");
      assertThat(victim.next("MESSAGE")).contains("\"tracks\"");
      attacker.connect("Bearer " + TestSignIn.token());
      attacker.send("SEND\ndestination:/topic/airspace.denmark\n\n{\"false\":\"aircraft\"}");
      assertThat(attacker.untilClosed()).anyMatch(frame -> frame.startsWith("ERROR"));
      assertThat(victim.received).noneMatch(frame -> frame.contains("false"));
    }
  }

  @Test
  @DisplayName("A connection ends with its token")
  void connectionEnds() throws Exception {
    // A token counts in whole seconds.
    Date soon = Date.from(Instant.now().plusSeconds(3).truncatedTo(ChronoUnit.SECONDS));
    try (RawStomp stomp = new RawStomp()) {
      stomp.connect("Bearer " + TestSignIn.token(claims -> claims.expirationTime(soon)));
      stomp.subscribe("/app/airspace.denmark/snapshot");
      stomp.next("MESSAGE");
      assertThat(stomp.closed).isNotDone();
      stomp.untilClosed();
      assertThat(Instant.now()).isBetween(soon.toInstant(), soon.toInstant().plusSeconds(2));
    }
  }

  private boolean isAnswer(String frame) {
    return frame.startsWith("CONNECTED") || frame.startsWith("MESSAGE");
  }

  /** What a request could carry instead of a valid token. */
  private static Map<String, String> notValid() {
    Date past = Date.from(Instant.now().minusSeconds(120));
    Map<String, String> credentials = new LinkedHashMap<>();
    credentials.put("nothing", null);
    credentials.put("not a token", "Bearer abc");
    credentials.put("password", "Basic b3AtNzpwYXNzd29yZA==");
    credentials.put("without signature", "Bearer " + TestSignIn.tokenWithoutSignature());
    credentials.put("signed by somebody else", "Bearer " + TestSignIn.tokenOfSomebodyElse());
    credentials.put("over", bearer(new JWTClaimsSet.Builder().expirationTime(past)));
    credentials.put("for another system", bearer(new JWTClaimsSet.Builder().audience("other")));
    credentials.put("of another issuer", bearer(new JWTClaimsSet.Builder().issuer("http://x.y")));
    credentials.put(
        "without an end", "Bearer " + TestSignIn.token(claims -> claims.expirationTime(null)));
    credentials.put(
        "without a name",
        "Bearer " + TestSignIn.token(claims -> claims.claim("preferred_username", null)));
    credentials.put(
        "with a name too long for the log",
        bearer(new JWTClaimsSet.Builder().claim("preferred_username", "x".repeat(65))));
    return credentials;
  }

  private static String bearer(JWTClaimsSet.Builder changes) {
    return "Bearer "
        + TestSignIn.token(
            claims -> {
              changes.getClaims().forEach(claims::claim);
              return claims;
            });
  }

  private Set<Endpoint> endpoints() throws IOException {
    Set<Endpoint> endpoints =
        new LinkedHashSet<>(
            List.of(
                new Endpoint("GET", "/"),
                new Endpoint("GET", "/error"),
                new Endpoint("GET", "/no/such/address"),
                new Endpoint("GET", "/api/v1/tracks/"),
                new Endpoint("HEAD", "/api/v1/tracks"),
                new Endpoint("OPTIONS", "/api/v1/tracks"),
                new Endpoint("GET", "/.well-known/oauth-protected-resource"),
                new Endpoint("GET", "/login"),
                new Endpoint("POST", "/logout"),
                new Endpoint("GET", "/actuator/env"),
                new Endpoint("GET", "/actuator/health/liveness/x"),
                new Endpoint("GET", "/ws/airspace/info")));
    for (HandlerMapping mapping : mappings) {
      if (mapping instanceof RequestMappingInfoHandlerMapping annotated) {
        for (RequestMappingInfo info : annotated.getHandlerMethods().keySet()) {
          Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
          for (String path : info.getPatternValues()) {
            (methods.isEmpty() ? Set.of(RequestMethod.GET, RequestMethod.POST) : methods)
                .forEach(method -> endpoints.add(new Endpoint(method.name(), filled(path))));
          }
        }
      }
    }
    Map<String, Map<String, Map<String, Object>>> contract =
        new Yaml().load(Files.readString(Path.of("../docs/api/openapi.yaml")));
    contract
        .get("paths")
        .forEach(
            (path, operations) ->
                operations.keySet().stream()
                    .filter(key -> !key.equals("parameters"))
                    .forEach(
                        method ->
                            endpoints.add(new Endpoint(method.toUpperCase(), filled(path)))));
    return endpoints;
  }

  private static String filled(String path) {
    return VARIABLE.matcher(path).replaceAll("1").replace("**", "x").replace("*", "x");
  }

  private HttpResponse<String> send(Endpoint endpoint, String authorization) throws Exception {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + endpoint.path()))
            .method(
                endpoint.method(),
                endpoint.method().matches("POST|PUT|PATCH")
                    ? BodyPublishers.ofString("{}")
                    : BodyPublishers.noBody())
            .header("Content-Type", "application/json");
    if (authorization != null) {
      request.header("Authorization", authorization);
    }
    return client.send(request.build(), BodyHandlers.ofString());
  }

  private Set<String> webSocketEndpoints() {
    Set<String> paths = new TreeSet<>();
    for (HandlerMapping mapping : mappings) {
      if (mapping instanceof SimpleUrlHandlerMapping urls) {
        urls.getUrlMap()
            .forEach(
                (path, handler) -> {
                  if (handler instanceof WebSocketHttpRequestHandler) {
                    paths.add(path);
                  }
                });
      }
    }
    return paths;
  }

  /** Those of the controllers, and the topics that the server writes to. */
  private List<String> destinations() {
    Stream<String> handled =
        messageHandler.getHandlerMethods().keySet().stream()
            .flatMap(info -> info.getDestinationConditions().getPatterns().stream())
            .map(pattern -> "/app" + pattern);
    return Stream.concat(handled, Stream.of("/topic/airspace.{region}"))
        .flatMap(
            pattern ->
                Arrays.stream(AirspaceRegion.values())
                    .map(
                        region ->
                            pattern
                                .replace("{region}", Matcher.quoteReplacement(region.id()))
                                .replace("{lastSequence}", "0")))
        .toList();
  }

  /** Writes the frames itself, because a proper client refuses to send the wrong ones. */
  private final class RawStomp implements WebSocket.Listener, AutoCloseable {

    final List<String> received = Collections.synchronizedList(new ArrayList<>());
    final CompletableFuture<Void> closed = new CompletableFuture<>();
    private final StringBuilder part = new StringBuilder();
    private final WebSocket socket;
    private int subscriptions;

    RawStomp() {
      socket =
          client
              .newWebSocketBuilder()
              .subprotocols("v12.stomp")
              .buildAsync(URI.create("ws://127.0.0.1:" + port + "/ws/airspace"), this)
              .join();
    }

    void connect(String authorization) {
      send(
          "CONNECT\naccept-version:1.2\nhost:x\nheart-beat:0,0\n"
              + (authorization == null ? "" : "Authorization:" + authorization + "\n")
              + "\n");
    }

    void subscribe(String destination) {
      send("SUBSCRIBE\nid:" + subscriptions++ + "\ndestination:" + destination + "\n\n");
    }

    void send(String frame) {
      try {
        socket.sendText(frame + "\0", true).get(5, TimeUnit.SECONDS);
      } catch (Exception ex) {
        // The server has closed it already. That is what most of these tests want.
      }
    }

    String next(String command) throws InterruptedException {
      for (int i = 0; i < 100; i++) {
        synchronized (received) {
          for (String frame : received) {
            if (frame.startsWith(command)) {
              return frame;
            }
          }
        }
        Thread.sleep(50);
      }
      throw new AssertionError("No " + command + " in " + received);
    }

    List<String> untilClosed() throws Exception {
      closed.get(8, TimeUnit.SECONDS);
      return List.copyOf(received);
    }

    @Override
    public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
      part.append(data);
      if (last) {
        received.add(part.toString());
        part.setLength(0);
      }
      webSocket.request(1);
      return null;
    }

    @Override
    public CompletionStage<?> onClose(WebSocket webSocket, int status, String reason) {
      closed.complete(null);
      return null;
    }

    @Override
    public void onError(WebSocket webSocket, Throwable error) {
      closed.complete(null);
    }

    @Override
    public void close() {
      socket.abort();
    }
  }
}
