package dk.helitrack.adapter.in.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jwt.JWTClaimsSet;
import jakarta.servlet.ServletContext;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.handler.SimpleUrlHandlerMapping;
import org.springframework.web.socket.server.support.WebSocketHttpRequestHandler;
import org.yaml.snakeyaml.Yaml;

/**
 * Scans the running server for anything that answers without a valid token (Sub-Task 3.6.1, {@code
 * HT-SEC-01}). It asks Spring what there is, so an endpoint that is added later is scanned too.
 */
class NothingAnswersWithoutTokenTest extends RunningServer {

  @Autowired private FilterChainProxy filters;
  @Autowired private ServletContext servletContext;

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

    // AccessMatrixTest shows that the same requests get through with the right token.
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
            "EmergencyAccessFilter",
            "RequestCacheAwareFilter",
            "SecurityContextHolderAwareRequestFilter",
            "AnonymousAuthenticationFilter",
            "SessionManagementFilter",
            "ExceptionTranslationFilter",
            "AuthorizationFilter",
            "AuditFilter");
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
    assertThat(send(readiness, "Bearer " + TestSignIn.tokenFor("administrator")).body())
        .contains("PostgreSQL");
    assertThat(send(readiness, "Bearer " + TestSignIn.tokenFor("operator")).body())
        .isEqualTo("{\"status\":\"UP\"}");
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
    List<String> patterns = destinationPatterns();
    assertThat(patterns).hasSize(6);
    List<String> destinations =
        patterns.stream().flatMap(pattern -> inEachRegion(pattern).stream()).toList();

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

  /** What there is, what the contract says there is, and what others have at these addresses. */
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
    mapped().forEach(each -> endpoints.add(new Endpoint(each.method(), filled(each.path()))));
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
}
