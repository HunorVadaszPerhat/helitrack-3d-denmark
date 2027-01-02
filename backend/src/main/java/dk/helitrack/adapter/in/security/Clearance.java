package dk.helitrack.adapter.in.security;

import dk.helitrack.domain.release.ReleaseLabel;
import org.springframework.security.core.Authentication;

/** The highest label that a user may see (Sub-Task 3.6.3). */
public final class Clearance {

  private Clearance() {}

  /** Without the permission, and without a user, it is the lowest. */
  public static ReleaseLabel of(Authentication user) {
    boolean restricted =
        user != null
            && user.getAuthorities().stream()
                .anyMatch(each -> Permission.SEE_RESTRICTED.name().equals(each.getAuthority()));
    return restricted ? ReleaseLabel.RESTRICTED : ReleaseLabel.OPEN;
  }
}
