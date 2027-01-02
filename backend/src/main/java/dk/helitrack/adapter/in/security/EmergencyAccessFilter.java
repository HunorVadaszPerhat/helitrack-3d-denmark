package dk.helitrack.adapter.in.security;

import dk.helitrack.application.emergency.EmergencyAccessService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Objects;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Adds the permissions of an emergency access, for one request (Sub-Task 3.6.5). It stands between
 * the token and the access rules. The next request asks again, so there is nothing to take away when
 * the time is over.
 *
 * <p>A WebSocket does not go through here. It stays open, and would keep the permissions.
 */
final class EmergencyAccessFilter extends OncePerRequestFilter {

  private final EmergencyAccessService emergencies;

  EmergencyAccessFilter(EmergencyAccessService emergencies) {
    this.emergencies = Objects.requireNonNull(emergencies, "emergencies must not be null");
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain next)
      throws ServletException, IOException {
    if (SecurityContextHolder.getContext().getAuthentication()
        instanceof JwtAuthenticationToken user) {
      Role.of(user)
          .filter(role -> role.inEmergency().isPresent())
          .flatMap(role -> emergencies.activeFor(user.getName(), role.name()))
          .ifPresent(
              access -> {
                SecurityContext context = SecurityContextHolder.createEmptyContext();
                context.setAuthentication(
                    new EmergencyUser(user, Role.valueOf(access.workingAs()), access));
                SecurityContextHolder.setContext(context);
              });
    }
    next.doFilter(request, response);
  }
}
