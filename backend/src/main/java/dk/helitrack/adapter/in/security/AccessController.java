package dk.helitrack.adapter.in.security;

import dk.helitrack.domain.emergency.EmergencyAccess;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Tells a page what its user may do, so that it shows no button which the server would refuse
 * (Sub-Task 3.6.2). The page does not decide anything: each request is checked again.
 */
@RestController
class AccessController {

  static final String PATH = "/api/v1/access";

  private final Clock clock;

  AccessController(Clock clock) {
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  /**
   * @param role the normal one. Null if the user has none, or more than one
   * @param permissions right now, also those of an emergency access
   * @param emergencyRole as which the user could work in an emergency. Null if there is none
   * @param emergencyAccess null if the user has none right now
   */
  record AccessView(
      String userName,
      Role role,
      List<Permission> permissions,
      Role emergencyRole,
      OwnEmergencyAccess emergencyAccess) {}

  /**
   * @param secondsLeft for the page, because its clock can be wrong
   */
  record OwnEmergencyAccess(Instant endsAt, long secondsLeft) {}

  @GetMapping(PATH)
  AccessView access(Authentication user) {
    Role role = Role.of(user).orElse(null);
    return new AccessView(
        user.getName(),
        role,
        Arrays.stream(Permission.values()).filter(permission -> has(user, permission)).toList(),
        role == null ? null : role.inEmergency().orElse(null),
        user instanceof EmergencyUser emergency ? own(emergency.access()) : null);
  }

  private static boolean has(Authentication user, Permission permission) {
    return user.getAuthorities().stream()
        .anyMatch(each -> permission.name().equals(each.getAuthority()));
  }

  private OwnEmergencyAccess own(EmergencyAccess access) {
    long left = Duration.between(clock.instant(), access.endsAt()).toMillis();
    return new OwnEmergencyAccess(access.endsAt(), Math.max(0, Math.ceilDiv(left, 1000)));
  }
}
