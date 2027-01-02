package dk.helitrack.adapter.in.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jayway.jsonpath.JsonPath;
import dk.helitrack.application.audit.AuditTrail;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Emergency access at a running server, whose clock the test moves (Sub-Task 3.6.5). */
@DirtiesContext
class EmergencyAccessTest extends RunningServer {

  private static final String PATH = "/api/v1/emergency-access";
  private static final String REASON = "Operator is ill, SIMSHU1 is missing";

  /** Only this server writes here, so its audit trail has one writer. */
  @DynamicPropertySource
  static void ownSchema(DynamicPropertyRegistry registry) {
    registry.add("HELITRACK_SCHEMA", () -> "emergency_test");
  }

  private static volatile Instant now = Instant.now();

  @TestConfiguration
  static class TestMovesTheTime {
    @Bean
    @Primary
    Clock movingClock() {
      return new Clock() {
        @Override
        public Instant instant() {
          return now;
        }

        @Override
        public ZoneId getZone() {
          return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
          return this;
        }
      };
    }
  }

  @Autowired private AuditTrail trail;
  @Autowired private JdbcTemplate database;

  private final String auditor = token("aud-1", Role.AUDITOR);

  @Test
  @DisplayName("3.6.5: access ends on time and appears in the auditor's queue")
  void endsOnTimeAndIsInTheQueue() throws Exception {
    String observer = token("obs-1", Role.OBSERVER);
    Set<Endpoint> normal = allowed(observer);
    assertThat(normal).isEqualTo(allowedBy(Role.OBSERVER));

    start(observer, 30);
    assertThat(allowed(observer)).isEqualTo(allowedBy(Role.OBSERVER, Role.OPERATOR));
    String access = get("/api/v1/access", observer);
    assertThat(JsonPath.<Integer>read(access, "$.emergencyAccess.secondsLeft")).isEqualTo(1800);
    Map<String, Object> waiting = newest(auditor);
    assertThat(waiting)
        .containsEntry("userName", "obs-1")
        .containsEntry("role", "OBSERVER")
        .containsEntry("workingAs", "OPERATOR")
        .containsEntry("reason", REASON)
        .containsEntry("active", true)
        .containsEntry("review", null);

    now = now.plus(Duration.ofMinutes(30)).minusMillis(1);
    assertThat(get("/api/v1/offshore-log", observer)).contains("entries");
    // Nobody signs out, nothing runs, and the token is still the same one.
    now = now.plusMillis(1);
    assertThat(allowed(observer)).isEqualTo(normal);
    assertThat(get("/api/v1/access", observer)).contains("\"emergencyAccess\":null");

    assertThat(newest(auditor)).containsEntry("active", false).containsEntry("userName", "obs-1");
  }

  @Test
  @DisplayName("3.6.5: one step only. Nobody climbs on, and nobody else gets anything")
  void oneStep() throws Exception {
    String operator = token("op-1", Role.OPERATOR);
    start(operator, 10);
    Set<Endpoint> allowed = allowed(operator);
    assertThat(allowed).isEqualTo(allowedBy(Role.OPERATOR, Role.SUPERVISOR));
    assertThat(allowed(token("op-2", Role.OPERATOR))).isEqualTo(allowedBy(Role.OPERATOR));
    assertThat(allowed(token("op-1", Role.OBSERVER)))
        .as("The same user with another role since")
        .isEqualTo(allowedBy(Role.OBSERVER));
    for (Role role : EnumSet.complementOf(EnumSet.of(Role.OBSERVER, Role.OPERATOR))) {
      assertThat(post(PATH, token("x-1", role), body(10)).statusCode()).as("%s", role).isEqualTo(403);
    }

    String observer = token("obs-2", Role.OBSERVER);
    start(observer, 10);
    assertThat(post(PATH, observer, body(10)).statusCode())
        .as("An operator could go on to supervisor")
        .isEqualTo(409);
    assertThat(allowed(observer)).isEqualTo(allowedBy(Role.OBSERVER, Role.OPERATOR));
    assertThat(post(PATH + "/end", observer, "").statusCode()).isEqualTo(204);
    assertThat(allowed(observer)).isEqualTo(allowedBy(Role.OBSERVER));
    assertThat(post(PATH + "/end", observer, "").statusCode()).isEqualTo(409);
  }

  @Test
  @DisplayName("3.6.5: a WebSocket would stay open, so it gets nothing")
  void webSocket() throws Exception {
    String observer = token("obs-3", Role.OBSERVER);
    start(observer, 10);
    try (RawStomp stomp = new RawStomp()) {
      stomp.connect(observer);
      stomp.next("CONNECTED");
      stomp.subscribe("/topic/restricted.airspace.denmark");
      stomp.send("DISCONNECT\nreceipt:end\n\n");
      assertThat(stomp.confirmed()).isFalse();
    }
  }

  @Test
  @DisplayName("3.6.5: colleagues see it at once, without the reason. An observer does not")
  void notice() throws Exception {
    String observer = token("obs-4", Role.OBSERVER);
    start(observer, 10);
    for (Role role :
        List.of(Role.OPERATOR, Role.SUPERVISOR, Role.INVESTIGATOR, Role.AUDITOR)) {
      String notice = get(PATH, token("c-1", role));
      assertThat(JsonPath.<List<String>>read(notice, "$[*].userName")).contains("obs-4");
      assertThat(notice).doesNotContain("SIMSHU1");
    }
    assertThat(post(PATH, token("obs-5", Role.OBSERVER), "{\"minutes\":5}").statusCode())
        .isEqualTo(400);
    assertThat(send(new Endpoint("GET", PATH), token("obs-5", Role.OBSERVER)).statusCode())
        .isEqualTo(403);
    now = now.plus(Duration.ofMinutes(10));
    assertThat(get(PATH, token("c-1", Role.OPERATOR))).doesNotContain("obs-4");
  }

  @Test
  @DisplayName("3.6.5, HT-SEC-02: the auditor finds what was done, and reviews it once")
  void review() throws Exception {
    String observer = token("obs-6", Role.OBSERVER);
    start(observer, 10);
    assertThat(post("/api/v1/offshore-log/notes", observer, "{\"text\":\"Called the deck\"}"))
        .extracting(HttpResponse::statusCode)
        .isEqualTo(204);
    get("/api/v1/offshore-log", observer);
    Map<String, Object> access = newest(auditor);
    String role = (String) access.get("recordedRole");
    assertThat(role)
        .isEqualTo("OBSERVER as OPERATOR (emergency access %s)", access.get("number"));
    assertThat(trail.before(Long.MAX_VALUE, "obs-6", role, 10))
        .extracting(record -> record.entry().action() + " " + record.entry().target())
        .containsExactly(
            "VIEW GET /api/v1/offshore-log",
            "RESULT POST /api/v1/offshore-log/notes",
            "CHANGE POST /api/v1/offshore-log/notes");
    assertThat(trail.before(Long.MAX_VALUE, "obs-6", "OBSERVER", 10).getLast().entry().detail())
        .contains(REASON);

    String review = PATH + "/" + access.get("number") + "/review";
    String verdict = "{\"justified\":true,\"comment\":\"The duty list says the same\"}";
    assertThat(post(review, auditor, verdict).statusCode()).as("Goes on").isEqualTo(409);
    assertThat(post(PATH + "/end", observer, "").statusCode()).isEqualTo(204);
    assertThat(post(review, observer, verdict).statusCode()).isEqualTo(403);
    assertThat(post(review, token("obs-6", Role.AUDITOR), verdict).statusCode())
        .as("The same person in another role")
        .isEqualTo(409);
    assertThat(post(review, auditor, "{\"comment\":\"Without a verdict\"}").statusCode())
        .isEqualTo(400);
    assertThat(post(review, auditor, verdict).statusCode()).isEqualTo(204);
    assertThat(post(review, token("aud-2", Role.AUDITOR), verdict).statusCode()).isEqualTo(409);
    List<Map<String, Object>> reviewed =
        JsonPath.read(get(PATH + "/queue", auditor), "$[?(@.userName == 'obs-6')]");
    assertThat(reviewed).hasSize(1);
    assertThat(reviewed.getFirst().get("review").toString())
        .contains("aud-1", "justified=true", "The duty list says the same");

    for (String table : List.of("", "_end", "_review")) {
      assertThatThrownBy(() -> database.execute("DELETE FROM emergency_access" + table))
          .hasMessageContaining("append-only");
    }
  }

  private void start(String token, int minutes) throws Exception {
    assertThat(post(PATH, token, body(minutes)).statusCode()).isEqualTo(204);
  }

  private static String body(int minutes) {
    return "{\"reason\":\"%s\",\"minutes\":%d}".formatted(REASON, minutes);
  }

  /** What the server answers, asked at every endpoint. Nothing in here makes sense as a change. */
  private Set<Endpoint> allowed(String token) throws Exception {
    Set<Endpoint> allowed = new LinkedHashSet<>();
    for (AccessRules.Rule rule : AccessRules.ALL) {
      Endpoint endpoint = new Endpoint(rule.method().name(), rule.path());
      if (endpoint.path().equals(PATH + "/end")) {
        continue;
      }
      if (send(endpoint, token).statusCode() != 403) {
        allowed.add(endpoint);
      }
    }
    return allowed;
  }

  private static Set<Endpoint> allowedBy(Role... roles) {
    Set<Endpoint> allowed = new LinkedHashSet<>();
    for (AccessRules.Rule rule : AccessRules.ALL) {
      for (Role role : roles) {
        if (role.permissions().contains(rule.permission())
            && !rule.path().equals(PATH + "/end")) {
          allowed.add(new Endpoint(rule.method().name(), rule.path()));
        }
      }
    }
    return allowed;
  }

  private Map<String, Object> newest(String token) throws Exception {
    List<Map<String, Object>> waiting =
        JsonPath.read(get(PATH + "/queue", token), "$[?(@.review == null)]");
    return waiting.getLast();
  }

  private String get(String path, String token) throws Exception {
    HttpResponse<String> response = send(new Endpoint("GET", path), token);
    assertThat(response.statusCode()).as(path).isEqualTo(200);
    return response.body();
  }

  private HttpResponse<String> post(String path, String token, String body) throws Exception {
    return send(new Endpoint("POST", path), token, body);
  }

  private static String token(String user, Role role) {
    return "Bearer "
        + TestSignIn.token(
            claims ->
                claims
                    .claim("preferred_username", user)
                    .claim("roles", List.of(role.nameInToken())));
  }
}
