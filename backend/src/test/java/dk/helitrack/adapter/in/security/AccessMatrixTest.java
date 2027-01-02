package dk.helitrack.adapter.in.security;

import static dk.helitrack.adapter.in.security.Role.ADMINISTRATOR;
import static dk.helitrack.adapter.in.security.Role.AUDITOR;
import static dk.helitrack.adapter.in.security.Role.INVESTIGATOR;
import static dk.helitrack.adapter.in.security.Role.OBSERVER;
import static dk.helitrack.adapter.in.security.Role.OPERATOR;
import static dk.helitrack.adapter.in.security.Role.SUPERVISOR;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Asks the running server for every endpoint with every role (Sub-Task 3.6.2, {@code HT-SEC-01}).
 * It compares the answers with the published matrix, so nobody gets access without a visible change
 * of that document.
 */
class AccessMatrixTest extends RunningServer {

  private static final Path DOCUMENT = Path.of("../docs/verification/access-matrix.md");
  private static final String PUBLISH = "helitrack.publish-access-matrix";
  private static final String START = "<!-- matrix -->\n";
  private static final String END = "\n<!-- end -->";

  private static final Endpoint ACCESS = new Endpoint("GET", AccessController.PATH);

  /** Measured once for all tests: who gets an answer. */
  private static Map<Endpoint, Set<Role>> answers;

  @BeforeEach
  void measure() throws Exception {
    if (answers != null) {
      return;
    }
    Map<Endpoint, Set<Role>> measured = new LinkedHashMap<>();
    for (Endpoint endpoint :
        mapped().stream()
            .sorted(Comparator.comparing(Endpoint::path).thenComparing(Endpoint::method))
            .toList()) {
      Set<Role> allowed = EnumSet.noneOf(Role.class);
      for (Role role : Role.values()) {
        if (answers(endpoint, TestSignIn.tokenFor(role.nameInToken()))) {
          allowed.add(role);
        }
      }
      measured.put(endpoint, allowed);
    }
    for (String pattern : destinationPatterns()) {
      Set<Role> allowed = EnumSet.noneOf(Role.class);
      for (Role role : Role.values()) {
        List<Boolean> regions = subscribes(pattern, TestSignIn.tokenFor(role.nameInToken()));
        assertThat(regions).as("%s in each region as %s", pattern, role).hasSize(1);
        if (regions.getFirst()) {
          allowed.add(role);
        }
      }
      measured.put(new Endpoint("SUBSCRIBE", pattern), allowed);
    }
    answers = measured;
  }

  @Test
  @DisplayName("3.6.2, HT-SEC-01: every endpoint against every role, as published")
  void matrixIsPublished() throws Exception {
    String document = Files.readString(DOCUMENT);
    int start = document.indexOf(START) + START.length();
    String published = document.substring(start, document.indexOf(END, start));
    if (Boolean.getBoolean(PUBLISH)) {
      Files.writeString(DOCUMENT, document.replace(published, matrix()));
      return;
    }
    assertThat(matrix())
        .as(
            "Who may do what has changed. If that is intended, publish it with -D%s=true, and look"
                + " at every changed line",
            PUBLISH)
        .isEqualTo(published);
  }

  @Test
  @DisplayName("3.6.2: duties are kept apart")
  void duties() {
    // Written by hand, not taken from the rules: this is what the roles are for.
    answers.forEach(
        (endpoint, roles) -> {
          boolean changes = !Set.of("GET", "SUBSCRIBE").contains(endpoint.method());
          if (endpoint.path().startsWith("/api/v1/emergency-access") && changes) {
            assertThat(roles)
                .as("Nobody reviews who can have it: %s", endpoint)
                .isEqualTo(
                    endpoint.path().endsWith("/review")
                        ? Set.of(AUDITOR)
                        : Set.of(OBSERVER, OPERATOR));
          } else if (changes) {
            assertThat(roles)
                .as("Who watches, investigates or audits changes nothing: %s", endpoint)
                .doesNotContain(OBSERVER, INVESTIGATOR, AUDITOR);
          }
          if (changes && roles.contains(ADMINISTRATOR)) {
            assertThat(roles)
                .as("Who runs the system does not do the work of others: %s", endpoint)
                .containsExactly(ADMINISTRATOR);
          }
          if (endpoint.path().matches(".*/(activations|hoist-exceptions)(/.*)?") && changes) {
            assertThat(roles)
                .as("An operator cannot approve an exception: %s", endpoint)
                .containsExactly(SUPERVISOR);
          }
          if (endpoint.path().matches(".*/(tracks|trail|alerting|search-areas|offshore-flights)")
              || endpoint.method().equals("SUBSCRIBE")) {
            assertThat(roles)
                .as("No need to know where aircraft are: %s", endpoint)
                .doesNotContain(ADMINISTRATOR, AUDITOR);
          }
          if (endpoint.path().contains("/restricted.")) {
            assertThat(roles)
                .as("No need to know of restricted aircraft: %s", endpoint)
                .containsExactlyInAnyOrder(OPERATOR, SUPERVISOR, INVESTIGATOR);
          }
          if (endpoint.path().startsWith("/api/v1/audit")) {
            assertThat(roles)
                .as("Nobody else, above all not who runs the system: %s", endpoint)
                .containsExactly(AUDITOR);
          }
          if (endpoint.path().matches(".*/(offshore-log|history|alerts|report\\.pdf)")) {
            assertThat(roles)
                .as("No need to know what colleagues have done: %s", endpoint)
                .containsExactlyInAnyOrder(OPERATOR, SUPERVISOR, INVESTIGATOR, AUDITOR);
          }
        });
  }

  @Test
  @DisplayName("Without exactly one role, only the answer that there is none")
  void withoutRole() throws Exception {
    for (String token :
        List.of(
            TestSignIn.tokenFor(),
            TestSignIn.token(claims -> claims.claim("roles", null)),
            TestSignIn.tokenFor("root"),
            TestSignIn.tokenFor("operator", "auditor"))) {
      for (Endpoint endpoint : answers.keySet()) {
        if (endpoint.method().equals("SUBSCRIBE")) {
          assertThat(subscribes(endpoint.path(), token)).as("%s", endpoint).containsExactly(false);
        } else {
          assertThat(answers(endpoint, token))
              .as("%s", endpoint)
              .isEqualTo(endpoint.equals(ACCESS));
        }
      }
      assertThat(send(ACCESS, "Bearer " + token).body())
          .isEqualTo("{\"userName\":\"op-7\",\"role\":null,\"permissions\":[],"
                  + "\"emergencyRole\":null,\"emergencyAccess\":null}");
    }
    assertThat(send(ACCESS, "Bearer " + TestSignIn.tokenFor("observer")).body())
        .isEqualTo(
            "{\"userName\":\"op-7\",\"role\":\"OBSERVER\","
                + "\"permissions\":[\"SEE_PICTURE\",\"SEE_FEEDS\","
                + "\"USE_EMERGENCY_ACCESS\"],\"emergencyRole\":\"OPERATOR\","
                + "\"emergencyAccess\":null}");
  }

  @Test
  @DisplayName("Each rule is for one endpoint, and each endpoint has a rule")
  void rulesAndEndpoints() {
    List<Endpoint> rules =
        AccessRules.ALL.stream()
            .map(rule -> new Endpoint(rule.method().name(), rule.path()))
            .toList();
    assertThat(rules).doesNotHaveDuplicates();
    Set<Endpoint> others =
        Set.of(ACCESS, new Endpoint("GET", "/error"), new Endpoint("POST", "/error"));
    assertThat(Stream.concat(rules.stream(), others.stream()))
        .as("An endpoint without a rule is refused for everybody. Add it to AccessRules")
        .containsExactlyInAnyOrderElementsOf(mapped());
  }

  /** An answer of the endpoint itself, also one that the request makes no sense. */
  private boolean answers(Endpoint endpoint, String token) throws Exception {
    HttpResponse<String> response = send(endpoint, "Bearer " + token);
    assertThat(response.statusCode()).as("%s", endpoint).isNotEqualTo(401);
    boolean refused = response.statusCode() == 403;
    assertThat(response.body().contains("HT_NOT_ALLOWED")).as("%s", endpoint).isEqualTo(refused);
    return !refused;
  }

  /** Each different result over all regions. */
  private List<Boolean> subscribes(String pattern, String token) throws Exception {
    Set<Boolean> results = new LinkedHashSet<>();
    for (String destination : inEachRegion(pattern)) {
      try (RawStomp stomp = new RawStomp()) {
        stomp.connect("Bearer " + token);
        stomp.next("CONNECTED");
        stomp.subscribe(destination);
        // The server confirms this, unless it has closed the connection because of the destination.
        stomp.send("DISCONNECT\nreceipt:end\n\n");
        results.add(stomp.confirmed());
      }
    }
    return List.copyOf(results);
  }

  private static String matrix() {
    String head =
        Stream.of(Role.values())
            .map(role -> role.name().charAt(0) + role.name().substring(1).toLowerCase(Locale.ROOT))
            .collect(Collectors.joining(" | ", "| | Address | ", " |\n"));
    return answers.entrySet().stream()
        .map(
            row ->
                Stream.of(Role.values())
                    .map(role -> row.getValue().contains(role) ? "yes" : "–")
                    .collect(
                        Collectors.joining(
                            " | ",
                            "| " + row.getKey().method() + " | `" + row.getKey().path() + "` | ",
                            " |")))
        .collect(Collectors.joining("\n", head + "|---|---|" + ":-:|".repeat(6) + "\n", ""));
  }
}
