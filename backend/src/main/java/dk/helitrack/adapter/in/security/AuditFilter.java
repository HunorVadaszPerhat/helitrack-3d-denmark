package dk.helitrack.adapter.in.security;

import dk.helitrack.adapter.in.security.AccessRules.Rule;
import dk.helitrack.adapter.in.security.AccessRules.Trace;
import dk.helitrack.application.audit.AuditTrail;
import dk.helitrack.application.audit.AuditUnavailableException;
import dk.helitrack.domain.audit.Actor;
import dk.helitrack.domain.audit.AuditEntry;
import dk.helitrack.domain.release.ReleaseLabel;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.SequenceInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Records who sees, exports or changes restricted data (Sub-Task 3.6.4, {@code HT-SEC-02}).
 *
 * <p>It stands directly behind the access rules and before all endpoints, and takes what to record
 * from the same table. So nobody can forget it at a new endpoint. It records first. If that is not
 * possible, the endpoint is not asked.
 */
final class AuditFilter extends OncePerRequestFilter {

  /** Enough for all texts that are recorded, with up to four bytes for a character. */
  private static final int RECORDED_BYTES = 4 * AuditEntry.MAX_TEXT;

  private record AuditedRule(Rule rule, RequestMatcher requests) {}

  /** The same way to compare addresses as in {@link SecurityConfiguration}. */
  private final List<AuditedRule> rules =
      AccessRules.ALL.stream()
          .map(
              rule ->
                  new AuditedRule(
                      rule,
                      PathPatternRequestMatcher.withDefaults()
                          .matcher(rule.method(), rule.path())))
          .toList();

  private final AuditTrail trail;
  private final HandlerExceptionResolver problems;

  AuditFilter(AuditTrail trail, HandlerExceptionResolver problems) {
    this.trail = Objects.requireNonNull(trail, "trail must not be null");
    this.problems = Objects.requireNonNull(problems, "problems must not be null");
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain next)
      throws ServletException, IOException {
    Rule rule = ruleFor(request);
    if (rule == null || rule.trace() == Trace.NOTHING) {
      next.doFilter(request, response);
      return;
    }
    Authentication user = SecurityContextHolder.getContext().getAuthentication();
    Actor actor = CurrentActor.of(user);
    String target =
        request.getMethod()
            + " "
            + request.getRequestURI()
            + (request.getQueryString() == null ? "" : "?" + request.getQueryString());
    HttpServletRequest asked = request;
    long change = 0;
    try {
      switch (rule.trace()) {
        case VIEW -> {
          if (canBeRestricted(rule, user)) {
            trail.view(actor, target);
          }
        }
        case EXPORT -> {
          if (canBeRestricted(rule, user)) {
            trail.export(actor, target);
          }
        }
        case CHANGE -> {
          byte[] start = request.getInputStream().readNBytes(RECORDED_BYTES);
          asked = new WithStart(request, start);
          change = trail.change(actor, target, new String(start, StandardCharsets.UTF_8));
        }
        case NOTHING -> throw new IllegalStateException("Was let through above");
      }
    } catch (AuditUnavailableException ex) {
      logger.error("Refused, because it cannot be recorded: " + ex.getMessage());
      problems.resolveException(request, response, null, ex);
      return;
    }
    if (rule.trace() != Trace.CHANGE) {
      next.doFilter(asked, response);
      return;
    }
    int status = HttpServletResponse.SC_INTERNAL_SERVER_ERROR;
    try {
      next.doFilter(asked, response);
      status = response.getStatus();
    } finally {
      try {
        trail.result(actor, target, change, status);
      } catch (AuditUnavailableException ex) {
        logger.error("The result of record " + change + " cannot be recorded", ex);
      }
    }
  }

  /** Null for the few addresses that need no permission. */
  private Rule ruleFor(HttpServletRequest request) {
    return rules.stream()
        .filter(each -> each.requests().matches(request))
        .map(AuditedRule::rule)
        .findFirst()
        .orElse(null);
  }

  /**
   * Whoever sees only open data gets only open data in the picture (Sub-Task 3.6.3). Everything
   * else, such as rejected messages, is not filtered.
   */
  private static boolean canBeRestricted(Rule rule, Authentication user) {
    return rule.permission() != Permission.SEE_PICTURE
        || Clearance.of(user) == ReleaseLabel.RESTRICTED;
  }

  /** A request of which somebody has read the start already. */
  private static final class WithStart extends HttpServletRequestWrapper {

    private final InputStream body;

    WithStart(HttpServletRequest request, byte[] start) throws IOException {
      super(request);
      this.body =
          new SequenceInputStream(new ByteArrayInputStream(start), request.getInputStream());
    }

    @Override
    public ServletInputStream getInputStream() {
      return new ServletInputStream() {
        private boolean finished;

        @Override
        public int read() throws IOException {
          int next = body.read();
          finished = next < 0;
          return next;
        }

        @Override
        public int read(byte[] bytes, int offset, int length) throws IOException {
          int count = body.read(bytes, offset, length);
          finished = count < 0;
          return count;
        }

        @Override
        public boolean isFinished() {
          return finished;
        }

        @Override
        public boolean isReady() {
          return true;
        }

        @Override
        public void setReadListener(ReadListener listener) {
          throw new UnsupportedOperationException("Nobody reads a body asynchronously here");
        }
      };
    }

    @Override
    public BufferedReader getReader() {
      return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
    }
  }
}
