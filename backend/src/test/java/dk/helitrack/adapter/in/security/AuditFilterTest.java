package dk.helitrack.adapter.in.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import dk.helitrack.application.audit.AuditTrail;
import dk.helitrack.application.audit.AuditUnavailableException;
import dk.helitrack.domain.audit.Actor;
import jakarta.servlet.FilterChain;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mockito;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerExceptionResolver;

/** What cannot be recorded does not happen (Sub-Task 3.6.4, {@code HT-SEC-02}). */
class AuditFilterTest {

  private static final Actor SUPERVISOR = new Actor("sup-1", "SUPERVISOR");

  private final AuditTrail trail = mock();
  private final HandlerExceptionResolver problems = mock();
  private final AuditFilter filter = new AuditFilter(trail, problems);

  @BeforeEach
  void signIn() {
    SecurityContextHolder.getContext()
        .setAuthentication(
            new TestingAuthenticationToken("sup-1", "", "SUPERVISOR", "SEE_RESTRICTED"));
  }

  @AfterEach
  void signOut() {
    SecurityContextHolder.clearContext();
  }

  @ParameterizedTest
  @CsvSource({
    "GET, /api/v1/tracks",
    "GET, /api/v1/offshore-log/handovers/3/report.pdf",
    "POST, /api/v1/alerts/7/clear",
    "DELETE, /api/v1/obstacles/turbines/hoist-exceptions/x"
  })
  @DisplayName("3.6.4, HT-SEC-02: no endpoint is asked if it cannot be recorded")
  void refused(String method, String path) throws Exception {
    AuditUnavailableException away = new AuditUnavailableException("away", null);
    doThrow(away).when(trail).view(any(), any());
    doThrow(away).when(trail).export(any(), any());
    when(trail.change(any(), any(), any())).thenThrow(away);
    FilterChain endpoint = mock();
    MockHttpServletRequest request = request(method, path);
    MockHttpServletResponse response = new MockHttpServletResponse();

    filter.doFilter(request, response, endpoint);

    verifyNoInteractions(endpoint);
    verify(problems).resolveException(request, response, null, away);
  }

  @Test
  @DisplayName("3.6.4, HT-SEC-02: it is recorded before the endpoint is asked")
  void before() throws Exception {
    MockHttpServletRequest request = request("GET", "/api/v1/tracks");
    request.setQueryString("provenance=LIVE");
    FilterChain endpoint =
        (asked, answer) -> verify(trail).view(SUPERVISOR, "GET /api/v1/tracks?provenance=LIVE");
    filter.doFilter(request, new MockHttpServletResponse(), endpoint);
  }

  @Test
  @DisplayName("3.6.4, HT-SEC-02: also a change that breaks has a result")
  void broken() {
    String target = "POST /api/v1/alerts/7/clear";
    when(trail.change(SUPERVISOR, target, "{\"a\":\"é\"}")).thenReturn(41L);
    MockHttpServletRequest request = request("POST", "/api/v1/alerts/7/clear");
    request.setContent("{\"a\":\"é\"}".getBytes(StandardCharsets.UTF_8));
    assertThatThrownBy(
            () ->
                filter.doFilter(
                    request,
                    new MockHttpServletResponse(),
                    (asked, answer) -> {
                      assertThat(new String(asked.getInputStream().readAllBytes(), "UTF-8"))
                          .isEqualTo("{\"a\":\"é\"}");
                      verify(trail, Mockito.never())
                          .result(any(), any(), Mockito.anyLong(), Mockito.anyInt());
                      throw new IllegalStateException("broken");
                    }))
        .hasMessage("broken");
    verify(trail).result(SUPERVISOR, target, 41, 500);
  }

  private static MockHttpServletRequest request(String method, String path) {
    return new MockHttpServletRequest(method, path);
  }
}
