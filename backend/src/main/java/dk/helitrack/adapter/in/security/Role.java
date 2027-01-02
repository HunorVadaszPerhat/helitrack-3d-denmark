package dk.helitrack.adapter.in.security;

import static dk.helitrack.adapter.in.security.Permission.APPROVE_EXCEPTIONS;
import static dk.helitrack.adapter.in.security.Permission.HANDLE_TRAFFIC;
import static dk.helitrack.adapter.in.security.Permission.REVIEW_EMERGENCY_ACCESS;
import static dk.helitrack.adapter.in.security.Permission.RUN_SYSTEM;
import static dk.helitrack.adapter.in.security.Permission.SEE_AUDIT;
import static dk.helitrack.adapter.in.security.Permission.SEE_FEEDS;
import static dk.helitrack.adapter.in.security.Permission.SEE_PICTURE;
import static dk.helitrack.adapter.in.security.Permission.SEE_RECORDS;
import static dk.helitrack.adapter.in.security.Permission.SEE_RESTRICTED;
import static dk.helitrack.adapter.in.security.Permission.USE_EMERGENCY_ACCESS;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.springframework.security.core.Authentication;

/**
 * The function of a user (Sub-Task 3.6.2). The sign-in service has the same names, in small
 * letters.
 *
 * <p>A user has exactly one. This keeps the duties apart: nobody can investigate their own work, or
 * check the records of a system that they run.
 *
 * <p>Whoever has SEE_RECORDS or HANDLE_TRAFFIC needs SEE_RESTRICTED, too. Nobody can separate
 * aircraft that they do not see, and a record with gaps that it does not mention is worse than none.
 * So the endpoints for these do not filter, and {@code RoleTest} holds the roles to it.
 */
enum Role {
  OBSERVER(SEE_PICTURE, SEE_FEEDS, USE_EMERGENCY_ACCESS),
  OPERATOR(
      SEE_PICTURE, SEE_RESTRICTED, SEE_FEEDS, SEE_RECORDS, HANDLE_TRAFFIC, USE_EMERGENCY_ACCESS),
  SUPERVISOR(
      SEE_PICTURE, SEE_RESTRICTED, SEE_FEEDS, SEE_RECORDS, HANDLE_TRAFFIC, APPROVE_EXCEPTIONS),
  INVESTIGATOR(SEE_PICTURE, SEE_RESTRICTED, SEE_FEEDS, SEE_RECORDS),
  ADMINISTRATOR(SEE_FEEDS, RUN_SYSTEM),
  AUDITOR(SEE_RECORDS, SEE_RESTRICTED, SEE_AUDIT, REVIEW_EMERGENCY_ACCESS);

  private final Set<Permission> permissions;

  Role(Permission... permissions) {
    this.permissions = Set.of(permissions);
  }

  Set<Permission> permissions() {
    return permissions;
  }

  /**
   * As whom somebody can work for a short time if nobody else is there (Sub-Task 3.6.5). One step,
   * and only for those who work with the picture. Whoever investigates, audits or runs the system
   * would lose the distance that the role is for.
   */
  Optional<Role> inEmergency() {
    return switch (this) {
      case OBSERVER -> Optional.of(OPERATOR);
      case OPERATOR -> Optional.of(SUPERVISOR);
      case SUPERVISOR, INVESTIGATOR, ADMINISTRATOR, AUDITOR -> Optional.empty();
    };
  }

  /** The one that a user was let in with. */
  static Optional<Role> of(Authentication user) {
    return Arrays.stream(values())
        .filter(
            role ->
                user.getAuthorities().stream()
                    .anyMatch(each -> role.name().equals(each.getAuthority())))
        .findFirst();
  }

  String nameInToken() {
    return name().toLowerCase(Locale.ROOT);
  }

  /** Empty also for somebody with several roles: one of them must not be picked by chance. */
  static Optional<Role> only(Collection<String> namesInToken) {
    List<Role> roles =
        Arrays.stream(values()).filter(role -> namesInToken.contains(role.nameInToken())).toList();
    return roles.size() == 1 ? Optional.of(roles.getFirst()) : Optional.empty();
  }
}
