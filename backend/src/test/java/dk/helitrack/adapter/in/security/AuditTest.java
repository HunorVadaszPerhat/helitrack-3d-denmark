package dk.helitrack.adapter.in.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jayway.jsonpath.JsonPath;
import dk.helitrack.adapter.in.security.AccessRules.Rule;
import dk.helitrack.adapter.in.security.AccessRules.Trace;
import dk.helitrack.application.audit.AuditTrail;
import dk.helitrack.domain.audit.AuditRecord;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * The audit trail of a running server, with the real insert-only role (Sub-Task 3.6.4, {@code
 * HT-SEC-02}, {@code HT-SEC-03}).
 */
// Nobody else uses this server.
@DirtiesContext
class AuditTest extends RunningServer {

  /** Only this server writes here. Otherwise there would be two writers of one chain. */
  private static final String SCHEMA = "audit_test";

  @DynamicPropertySource
  static void ownSchema(DynamicPropertyRegistry registry) {
    registry.add("HELITRACK_SCHEMA", () -> SCHEMA);
  }

  @Autowired private AuditTrail trail;
  @Autowired private JdbcTemplate database;

  private final String auditor = "Bearer " + TestSignIn.tokenFor("auditor");

  @Test
  @DisplayName("3.6.4, HT-SEC-02: each endpoint with restricted data leaves a trace")
  void everyEndpoint() throws Exception {
    int recorded = 0;
    for (Rule rule : AccessRules.ALL) {
      for (Role role : Role.values()) {
        long before = last();
        // A user name for each, because looking twice at the same thing is recorded once.
        String user = "u" + AccessRules.ALL.indexOf(rule) + "-" + role;
        String token =
            TestSignIn.token(
                claims ->
                    claims
                        .claim("preferred_username", user)
                        .claim("roles", List.of(role.nameInToken())));
        Endpoint endpoint = new Endpoint(rule.method().name(), rule.path());
        HttpResponse<String> response =
            send(endpoint, "Bearer " + token, "{\"reason\":\"Übung\"}");
        List<AuditRecord> records = trail.before(Long.MAX_VALUE, user, null, 10).reversed();

        boolean allowed = role.permissions().contains(rule.permission());
        boolean onlyOpenData =
            rule.permission() == Permission.SEE_PICTURE
                && !role.permissions().contains(Permission.SEE_RESTRICTED);
        if (!allowed || rule.trace() == Trace.NOTHING || onlyOpenData) {
          assertThat(records).as("%s as %s", endpoint, role).isEmpty();
          continue;
        }
        recorded++;
        String target = endpoint.method() + " " + filled(endpoint.path());
        assertThat(records.getFirst().sequence()).isEqualTo(before + 1);
        assertThat(records.getFirst().entry().actor().role()).isEqualTo(role.name());
        assertThat(records.getFirst().entry().action()).isEqualTo(rule.trace().name());
        assertThat(records)
            .allSatisfy(record -> assertThat(record.entry().target()).isEqualTo(target));
        if (rule.trace() == Trace.CHANGE) {
          assertThat(records).as("%s as %s", endpoint, role).hasSize(2);
          assertThat(records.getFirst().entry().detail())
              .isEqualTo(endpoint.method().equals("POST") ? "{\"reason\":\"Übung\"}" : "");
          assertThat(records.getLast().entry().action()).isEqualTo("RESULT");
          assertThat(records.getLast().entry().detail())
              .isEqualTo("Status %d for record %d", response.statusCode(), before + 1);
        } else {
          assertThat(records).as("%s as %s", endpoint, role).hasSize(1);
        }
      }
    }
    assertThat(recorded).as("This test would also pass without any rule").isGreaterThan(70);
    assertThat(trail.check().problems()).isEmpty();
  }

  @Test
  @DisplayName("3.6.4, HT-SEC-02: a subscription to restricted tracks leaves a trace")
  void webSocket() throws Exception {
    for (String destination :
        List.of("/topic/airspace.denmark", "/topic/restricted.airspace.denmark")) {
      try (RawStomp stomp = new RawStomp()) {
        stomp.connect(
            "Bearer "
                + TestSignIn.token(claims -> claims.claim("preferred_username", "ws-1")));
        stomp.next("CONNECTED");
        stomp.subscribe(destination);
        stomp.send("DISCONNECT\nreceipt:end\n\n");
        assertThat(stomp.confirmed()).isTrue();
      }
    }
    assertThat(trail.before(Long.MAX_VALUE, "ws-1", null, 10))
        .extracting(record -> record.entry().target())
        .containsExactly("SUBSCRIBE /topic/restricted.airspace.denmark");
  }

  @Test
  @DisplayName("3.6.4: a long request arrives complete, and is cut in the record only")
  void longRequest() throws Exception {
    String token = TestSignIn.token(claims -> claims.claim("preferred_username", "long-1"));
    String text = "ä".repeat(100_000);
    HttpResponse<String> response =
        send(
            new Endpoint("POST", "/api/v1/alerts/1/suppress"),
            "Bearer " + token,
            "{\"reason\":\"" + text + "\"}");
    assertThat(response.statusCode()).as("Read to the end: there is no alert 1").isEqualTo(404);
    assertThat(trail.before(Long.MAX_VALUE, "long-1", null, 10).getLast().entry().detail())
        .startsWith("{\"reason\":\"ää")
        .endsWith("ä [cut]");
  }

  @Test
  @DisplayName("3.6.4, HT-SEC-03: editing or deleting one row as database superuser is detected")
  void superuser() throws Exception {
    for (int i = 0; i < 6; i++) {
      assertThat(
              send(
                      new Endpoint("GET", "/api/v1/offshore-log/handovers/" + i + "/report.pdf"),
                      "Bearer " + TestSignIn.token())
                  .statusCode())
          .isEqualTo(404);
    }
    assertThat(check()).containsEntry("intact", true);
    long last = last();

    for (String change :
        List.of(
            "UPDATE audit_record SET user_name = 'somebody' WHERE sequence = ",
            "UPDATE audit_record SET role = 'OBSERVER' WHERE sequence = ",
            "UPDATE audit_record SET action = 'VIEW' WHERE sequence = ",
            "UPDATE audit_record SET target = target || chr(10) WHERE sequence = ",
            "UPDATE audit_record SET detail = ' ' WHERE sequence = ",
            "UPDATE audit_record SET at = at + INTERVAL '1 microsecond' WHERE sequence = ",
            "UPDATE audit_record SET previous_hash = hash WHERE sequence = ",
            "UPDATE audit_record SET hash = upper(hash) || 'x' WHERE sequence = ",
            "UPDATE audit_record SET sequence = sequence + 1000 WHERE sequence = ",
            "DELETE FROM audit_record WHERE sequence = ")) {
      // The newest one, too: nothing follows it that could have its hash.
      for (long row : List.of(last - 3, last)) {
        try (Connection superuser = asSuperuser();
            Statement sql = superuser.createStatement()) {
          sql.execute("CREATE TABLE before AS TABLE audit_record");
          assertThat(sql.executeUpdate(change + row)).isEqualTo(1);

          Map<String, Object> result = check();
          assertThat(result).as(change + row).containsEntry("intact", false);
          assertThat(result.get("problems").toString()).contains("ecord").contains("" + row);

          sql.execute("DELETE FROM audit_record");
          sql.execute("INSERT INTO audit_record TABLE before");
          sql.execute("DROP TABLE before");
        }
        assertThat(check()).as("after putting it back").containsEntry("intact", true);
      }
    }
    try (Connection superuser = asSuperuser();
        Statement sql = superuser.createStatement()) {
      sql.execute(
          "INSERT INTO audit_record SELECT sequence + 1, at, user_name, role, action, target,"
              + " detail, hash, hash FROM audit_record WHERE sequence = "
              + last);
      assertThat(check().get("problems").toString()).contains("not written here");
      sql.execute("DELETE FROM audit_record WHERE sequence > " + last);
    }
    assertThat(check()).containsEntry("intact", true);
  }

  @Test
  @DisplayName("3.6.4: one role can only add, and the other one can only read")
  void roles() throws Exception {
    send(new Endpoint("GET", "/api/v1/alerts"), "Bearer " + TestSignIn.token());
    List<String> everybody =
        List.of(
            "UPDATE audit_record SET detail = ''",
            "DELETE FROM audit_record",
            "TRUNCATE audit_record",
            "DROP TABLE audit_record",
            "ALTER TABLE audit_record DISABLE TRIGGER ALL",
            "SET session_replication_role = replica");
    refused("helitrack_audit", everybody);
    refused("helitrack_audit", List.of("SELECT * FROM audit_record", "TABLE identity_change"));
    refused("helitrack_app", everybody);
    refused(
        "helitrack_app",
        List.of("INSERT INTO audit_record VALUES (99, now(), '', '', 'VIEW', '', '', '', '')"));
    for (String refused :
        List.of(
            "UPDATE audit_record SET detail = ''",
            "DELETE FROM audit_record",
            "TRUNCATE audit_record")) {
      assertThatThrownBy(() -> database.execute(refused)).hasMessageContaining("append-only");
    }
  }

  @Test
  @DisplayName("3.6.4: the auditor reads it page by page, or for one user")
  void reads() throws Exception {
    for (int i = 0; i < 103; i++) {
      String user = i % 2 == 0 ? "even" : "odd";
      send(
          new Endpoint("GET", "/api/v1/offshore-log/handovers/" + i + "/report.pdf"),
          "Bearer " + TestSignIn.token(claims -> claims.claim("preferred_username", user)));
    }
    String newest = get("/api/v1/audit");
    List<Integer> numbers = JsonPath.read(newest, "$.records[*].sequence");
    assertThat(numbers).hasSize(100).isSortedAccordingTo((a, b) -> b - a);
    assertThat(JsonPath.<Boolean>read(newest, "$.older")).isTrue();
    assertThat(newest).doesNotContain("previousHash");
    List<Integer> next =
        JsonPath.read(get("/api/v1/audit?before=" + numbers.getLast()), "$.records[*].sequence");
    assertThat(next.getFirst()).isEqualTo(numbers.getLast() - 1);

    String odd = get("/api/v1/audit?userName=odd");
    assertThat(JsonPath.<List<String>>read(odd, "$.records[*].userName"))
        .hasSize(51)
        .containsOnly("odd");
    assertThat(JsonPath.<Boolean>read(odd, "$.older")).isFalse();
  }

  private static void refused(String role, List<String> statements) throws SQLException {
    try (Connection connection =
            DriverManager.getConnection(
                POSTGRES.getJdbcUrl() + "&currentSchema=" + SCHEMA + ",public",
                role,
                POSTGRES.getPassword());
        Statement sql = connection.createStatement()) {
      for (String statement : statements) {
        assertThatThrownBy(() -> sql.execute(statement))
            .as("%s as %s", statement, role)
            .hasMessageMatching("(?s).*(permission denied|must be owner).*");
      }
    }
  }

  private String get(String url) throws Exception {
    HttpResponse<String> response = send(new Endpoint("GET", url), auditor);
    assertThat(response.statusCode()).isEqualTo(200);
    return response.body();
  }

  private Map<String, Object> check() throws Exception {
    return JsonPath.read(get("/api/v1/audit/check"), "$");
  }

  private long last() {
    return trail.before(Long.MAX_VALUE, null, null, 1).stream()
        .mapToLong(AuditRecord::sequence)
        .findFirst()
        .orElse(0);
  }

  /** Without triggers and rules for foreign keys. Only a superuser can do that. */
  private Connection asSuperuser() throws SQLException {
    Connection connection =
        DriverManager.getConnection(
            POSTGRES.getJdbcUrl() + "&currentSchema=" + SCHEMA + ",public",
            POSTGRES.getUsername(),
            POSTGRES.getPassword());
    try (Statement sql = connection.createStatement()) {
      sql.execute("SET session_replication_role = replica");
    }
    return connection;
  }
}
