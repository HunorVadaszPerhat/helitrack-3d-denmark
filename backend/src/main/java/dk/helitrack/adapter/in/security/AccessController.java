package dk.helitrack.adapter.in.security;

import java.util.List;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Tells a page what its user may do, so that it shows no button which the server would refuse
 * (Sub-Task 3.6.2). The page does not decide anything: each request is checked again.
 */
@RestController
class AccessController {

  static final String PATH = "/api/v1/access";

  /**
   * @param role null if the user has none, or more than one
   */
  record AccessView(String userName, Role role, List<Permission> permissions) {}

  @GetMapping(PATH)
  AccessView access(Authentication user) {
    List<String> granted =
        user.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList();
    Role role = null;
    for (Role each : Role.values()) {
      if (granted.contains(each.name())) {
        role = each;
      }
    }
    List<Permission> permissions =
        role == null ? List.of() : role.permissions().stream().sorted().toList();
    return new AccessView(user.getName(), role, permissions);
  }
}
