package dk.helitrack.adapter.in.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class RoleTest {

  @Test
  @DisplayName("3.6.2: nobody has two roles, whichever they are")
  void oneRoleOnly() {
    for (Role one : Role.values()) {
      assertThat(Role.only(List.of(one.nameInToken(), "something else"))).contains(one);
      for (Role other : Role.values()) {
        if (one != other) {
          assertThat(Role.only(List.of(one.nameInToken(), other.nameInToken()))).isEmpty();
        }
      }
    }
    assertThat(Role.only(List.of())).isEmpty();
    assertThat(Role.only(List.of("OPERATOR", "operator "))).isEmpty();
  }

  @Test
  @DisplayName("3.6.3: whoever sees records or handles traffic sees everything")
  void recordsAreNotFiltered() {
    for (Role role : Role.values()) {
      if (role.permissions().contains(Permission.SEE_RECORDS)
          || role.permissions().contains(Permission.HANDLE_TRAFFIC)) {
        assertThat(role.permissions()).as("%s", role).contains(Permission.SEE_RESTRICTED);
      }
    }
    assertThat(Role.OBSERVER.permissions()).doesNotContain(Permission.SEE_RESTRICTED);
    assertThat(Role.ADMINISTRATOR.permissions()).doesNotContain(Permission.SEE_RESTRICTED);
  }

  @Test
  @DisplayName("3.6.5: one step up, only for those who work with the picture")
  void inEmergency() {
    for (Role role : Role.values()) {
      assertThat(role.permissions().contains(Permission.USE_EMERGENCY_ACCESS))
          .as("%s", role)
          .isEqualTo(role.inEmergency().isPresent());
      role.inEmergency()
          .ifPresent(
              next -> {
                // Nobody gets the work of those who watch or run the system.
                assertThat(next).isIn(Role.OPERATOR, Role.SUPERVISOR);
                assertThat(role.permissions())
                    .doesNotContain(Permission.REVIEW_EMERGENCY_ACCESS, Permission.SEE_AUDIT);
              });
    }
    assertThat(Role.AUDITOR.inEmergency()).isEmpty();
    assertThat(Role.ADMINISTRATOR.inEmergency()).isEmpty();
  }

  @Test
  @DisplayName("The sign-in service has the same roles, and puts them into the tokens")
  void realmHasTheSameRoles() {
    JsonNode realm =
        JsonMapper.builder().build().readTree(Path.of("../infra/keycloak/helitrack-realm.json"));
    List<String> names = Arrays.stream(Role.values()).map(Role::nameInToken).toList();
    assertThat(realm.at("/roles/realm").valueStream().map(role -> role.path("name").asString()))
        .containsExactlyElementsOf(names);
    assertThat(realm.path("scopeMappings").valueStream()).hasSize(2);
    for (JsonNode scope : realm.path("scopeMappings")) {
      assertThat(scope.path("roles").valueStream().map(JsonNode::asString))
          .as(scope.path("client").asString())
          .containsExactlyElementsOf(names);
    }
  }
}
