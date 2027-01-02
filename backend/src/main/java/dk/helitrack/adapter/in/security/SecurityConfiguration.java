package dk.helitrack.adapter.in.security;

import dk.helitrack.adapter.in.websocket.StompWebSocketConfiguration;
import dk.helitrack.application.audit.AuditTrail;
import dk.helitrack.application.emergency.EmergencyAccessService;
import dk.helitrack.domain.offshore.OffshoreFlight;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationProvider;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Denies by default (Sub-Task 3.6.1, {@code HT-SEC-01}). Every request needs an access token from
 * the sign-in service, also for addresses that do not exist, and for those that somebody adds later.
 *
 * <p>Spring Boot builds the decoder from {@code spring.security.oauth2.resourceserver.jwt}. It
 * checks the signature, the times, the issuer and the audience.
 */
@Configuration
class SecurityConfiguration {

  private static final String NAME = "preferred_username";
  private static final String ROLES = "roles";

  /** They say only "up" or "down". Container platforms ask them, and cannot sign in. */
  static final String[] WITHOUT_TOKEN = {
    "/actuator/health/liveness", "/actuator/health/readiness"
  };

  @Bean
  SecurityFilterChain denyByDefault(
      HttpSecurity http,
      AuthenticationManager accessTokens,
      EmergencyAccessService emergencies,
      AuditTrail trail,
      @Qualifier("handlerExceptionResolver") HandlerExceptionResolver problems) {
    return http.authorizeHttpRequests(
            requests ->
                requests
                    .requestMatchers(HttpMethod.GET, WITHOUT_TOKEN)
                    .permitAll()
                    // A browser cannot send a token when it opens a WebSocket. Nothing is answered
                    // there before the first frame with a token, see StompTokenGuard.
                    .requestMatchers(HttpMethod.GET, StompWebSocketConfiguration.WS_ENDPOINT)
                    .permitAll()
                    // The page has to learn that its user has no role.
                    .requestMatchers(HttpMethod.GET, AccessController.PATH)
                    .authenticated()
                    // The server itself goes on to /error, to describe what went wrong.
                    .dispatcherTypeMatchers(DispatcherType.ERROR)
                    .authenticated())
        .authorizeHttpRequests(SecurityConfiguration::onlyWithPermission)
        // Not with oauth2ResourceServer(): that adds an address which answers without a token.
        .addFilterAt(tokenFilter(accessTokens, problems), BasicAuthenticationFilter.class)
        // Before the access rules are asked.
        .addFilterAfter(new EmergencyAccessFilter(emergencies), BasicAuthenticationFilter.class)
        // After everybody else was refused, and before the first endpoint.
        .addFilterAfter(new AuditFilter(trail, problems), AuthorizationFilter.class)
        .exceptionHandling(
            refused ->
                refused
                    .authenticationEntryPoint(
                        (request, response, ex) -> refuse(problems, request, response, ex))
                    .accessDeniedHandler(
                        (request, response, ex) ->
                            problems.resolveException(request, response, null, ex)))
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        // Another site can make a browser send a cookie, but not this header. There are no cookies.
        .csrf(AbstractHttpConfigurer::disable)
        // Signing out is done at the sign-in service. This would answer without a token.
        .logout(AbstractHttpConfigurer::disable)
        .build();
  }

  private static void onlyWithPermission(
      AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry
          requests) {
    for (AccessRules.Rule rule : AccessRules.ALL) {
      requests
          .requestMatchers(rule.method(), rule.path())
          .hasAuthority(rule.permission().name());
    }
    requests.anyRequest().denyAll();
  }

  /** For requests, and for the first frame of a WebSocket. */
  @Bean
  AuthenticationManager accessTokens(JwtDecoder decoder, JwtAuthenticationConverter users) {
    JwtAuthenticationProvider provider = new JwtAuthenticationProvider(decoder);
    provider.setJwtAuthenticationConverter(users);
    return new ProviderManager(provider);
  }

  /** The name goes into every record of what somebody did, so a token without one is of no use. */
  @Bean
  OAuth2TokenValidator<Jwt> tokenSaysWho() {
    return new DelegatingOAuth2TokenValidator<>(
        new JwtClaimValidator<Object>(JwtClaimNames.EXP, Objects::nonNull),
        new JwtClaimValidator<Object>(
            NAME,
            name ->
                name instanceof String text
                    && !text.isBlank()
                    && text.length() <= OffshoreFlight.MAX_OPERATOR_LENGTH));
  }

  @Bean
  JwtAuthenticationConverter usersInTokens() {
    JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
    converter.setPrincipalClaimName(NAME);
    converter.setJwtGrantedAuthoritiesConverter(SecurityConfiguration::authorities);
    return converter;
  }

  /** The role and its permissions. */
  private static Collection<GrantedAuthority> authorities(Jwt token) {
    return Role.only(Objects.requireNonNullElse(token.getClaimAsStringList(ROLES), List.of()))
        .map(
            role ->
                Stream.concat(Stream.of(role), role.permissions().stream())
                    .<GrantedAuthority>map(each -> new SimpleGrantedAuthority(each.name()))
                    .toList())
        .orElse(List.of());
  }

  private static BearerTokenAuthenticationFilter tokenFilter(
      AuthenticationManager accessTokens, HandlerExceptionResolver problems) {
    BearerTokenAuthenticationFilter filter = new BearerTokenAuthenticationFilter(accessTokens);
    filter.setAuthenticationFailureHandler(
        (request, response, ex) -> {
          if (ex instanceof AuthenticationServiceException) {
            // The sign-in service is away. The client has done nothing wrong.
            problems.resolveException(request, response, null, ex);
          } else {
            refuse(problems, request, response, ex);
          }
        });
    return filter;
  }

  private static void refuse(
      HandlerExceptionResolver problems,
      HttpServletRequest request,
      HttpServletResponse response,
      AuthenticationException ex) {
    BearerTokenAuthenticationEntryPoint header = new BearerTokenAuthenticationEntryPoint();
    header.setResourceMetadataParameterResolver(any -> null);
    header.commence(request, response, ex);
    problems.resolveException(request, response, null, ex);
  }
}
