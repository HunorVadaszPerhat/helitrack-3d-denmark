package dk.helitrack.adapter.in.security;

import dk.helitrack.application.live.AirspaceRegion;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.net.http.WebSocket;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.messaging.simp.annotation.support.SimpAnnotationMethodMessageHandler;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.RequestMappingInfoHandlerMapping;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/** The whole server with its real security, for tests that ask it from outside (Feature 3.6). */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = {"spring.config.import=", "helitrack.simulator.feeder.enabled=false"})
abstract class RunningServer {

  private static final DockerImageName POSTGIS_IMAGE =
      DockerImageName.parse("postgis/postgis:17-3.7").asCompatibleSubstituteFor("postgres");

  static final PostgreSQLContainer POSTGRES =
      new PostgreSQLContainer(POSTGIS_IMAGE)
          .withDatabaseName("helitrack")
          .withUsername("helitrack_owner")
          .withPassword("testcontainers-ephemeral-only")
          .withInitScript("audit/role.sql");

  static {
    // For both tests, as both have the same server. It ends with the tests.
    POSTGRES.start();
  }

  @DynamicPropertySource
  static void registerProperties(DynamicPropertyRegistry registry) {
    registry.add(
        "spring.datasource.url",
        () -> POSTGRES.getJdbcUrl() + "&currentSchema=${HELITRACK_SCHEMA:helitrack},public");
    registry.add("spring.datasource.username", POSTGRES::getUsername);
    registry.add("spring.datasource.password", POSTGRES::getPassword);
    registry.add("spring.flyway.user", POSTGRES::getUsername);
    registry.add("spring.flyway.password", POSTGRES::getPassword);
    registry.add("spring.flyway.create-schemas", () -> "true");
    registry.add("helitrack.audit.password", () -> "testcontainers-ephemeral-only");
    TestSignIn.register(registry);
  }

  record Endpoint(String method, String path) {}

  private static final Pattern VARIABLE = Pattern.compile("\\{[^/]+}");

  @LocalServerPort private int port;
  @Autowired List<HandlerMapping> mappings;
  @Autowired private SimpAnnotationMethodMessageHandler messageHandler;

  private final HttpClient client = HttpClient.newHttpClient();

  /** What Spring has, with the addresses as they are written at the endpoints. */
  final Set<Endpoint> mapped() {
    Set<Endpoint> endpoints = new LinkedHashSet<>();
    for (HandlerMapping mapping : mappings) {
      if (mapping instanceof RequestMappingInfoHandlerMapping annotated) {
        for (RequestMappingInfo info : annotated.getHandlerMethods().keySet()) {
          Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
          for (String path : info.getPatternValues()) {
            (methods.isEmpty() ? Set.of(RequestMethod.GET, RequestMethod.POST) : methods)
                .forEach(method -> endpoints.add(new Endpoint(method.name(), path)));
          }
        }
      }
    }
    return endpoints;
  }

  static String filled(String path) {
    return VARIABLE.matcher(path).replaceAll("1").replace("**", "x").replace("*", "x");
  }

  final HttpResponse<String> send(Endpoint endpoint, String authorization) throws Exception {
    return send(endpoint, authorization, "{}");
  }

  final HttpResponse<String> send(Endpoint endpoint, String authorization, String body)
      throws Exception {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + filled(endpoint.path())))
            .method(
                endpoint.method(),
                endpoint.method().matches("POST|PUT|PATCH")
                    ? BodyPublishers.ofString(body)
                    : BodyPublishers.noBody())
            .header("Content-Type", "application/json");
    if (authorization != null) {
      request.header("Authorization", authorization);
    }
    return client.send(request.build(), BodyHandlers.ofString());
  }

  /** Those of the controllers, and the topics that the server writes to. */
  final List<String> destinationPatterns() {
    Stream<String> handled =
        messageHandler.getHandlerMethods().keySet().stream()
            .flatMap(info -> info.getDestinationConditions().getPatterns().stream())
            .map(pattern -> "/app" + pattern);
    return Stream.concat(
            handled,
            Stream.of("/topic/airspace.{region}", "/topic/restricted.airspace.{region}"))
        .toList();
  }

  static List<String> inEachRegion(String pattern) {
    return Arrays.stream(AirspaceRegion.values())
        .map(region -> pattern.replace("{region}", region.id()).replace("{lastSequence}", "0"))
        .toList();
  }

  /** Writes the frames itself, because a proper client refuses to send the wrong ones. */
  final class RawStomp implements WebSocket.Listener, AutoCloseable {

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
      for (int i = 0; i < 500; i++) {
        synchronized (received) {
          for (String frame : received) {
            if (frame.startsWith(command)) {
              return frame;
            }
          }
        }
        Thread.sleep(10);
      }
      throw new AssertionError("No " + command + " in " + received);
    }

    /** False if the connection has ended without a receipt. Its reason can get lost on the way. */
    boolean confirmed() throws InterruptedException {
      for (int i = 0; i < 1000; i++) {
        boolean ended = closed.isDone();
        if (List.copyOf(received).stream().anyMatch(frame -> frame.startsWith("RECEIPT"))) {
          return true;
        }
        if (ended) {
          return false;
        }
        Thread.sleep(10);
      }
      throw new AssertionError("Neither a receipt nor an end: " + received);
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
