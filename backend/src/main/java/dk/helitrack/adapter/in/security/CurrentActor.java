package dk.helitrack.adapter.in.security;

import dk.helitrack.domain.audit.Actor;
import org.springframework.security.core.Authentication;

/** Who it was, for the audit trail (Sub-Task 3.6.4). */
public final class CurrentActor {

  private CurrentActor() {}

  /** Only for somebody whom the access rules have let in. So there is a role. */
  public static Actor of(Authentication user) {
    return new Actor(
        user.getName(),
        user instanceof EmergencyUser emergency
            ? EmergencyUser.recordedRole(emergency.access())
            : Role.of(user).orElseThrow().name());
  }
}
