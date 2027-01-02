package dk.helitrack.adapter.in.security;

import dk.helitrack.domain.emergency.EmergencyAccess;
import java.util.Objects;
import java.util.stream.Stream;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * Somebody who may do the work of a higher role for a short time (Sub-Task 3.6.5). Keeps the normal
 * role, so that nobody climbs from one emergency access to the next.
 */
final class EmergencyUser extends JwtAuthenticationToken {

  private static final long serialVersionUID = 1L;

  private final transient EmergencyAccess access;

  EmergencyUser(JwtAuthenticationToken user, Role workingAs, EmergencyAccess access) {
    super(
        user.getToken(),
        Stream.concat(
                user.getAuthorities().stream(),
                workingAs.permissions().stream()
                    .map(permission -> new SimpleGrantedAuthority(permission.name())))
            .distinct()
            .toList(),
        user.getName());
    this.access = Objects.requireNonNull(access, "access must not be null");
  }

  EmergencyAccess access() {
    return access;
  }

  /** In place of the role in the audit trail, so that the work of one access can be found. */
  static String recordedRole(EmergencyAccess access) {
    return "%s as %s (emergency access %d)"
        .formatted(access.role(), access.workingAs(), access.number());
  }
}
