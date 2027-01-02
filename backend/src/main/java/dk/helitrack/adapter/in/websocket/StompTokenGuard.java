package dk.helitrack.adapter.in.websocket;

import dk.helitrack.adapter.in.security.CurrentActor;
import dk.helitrack.adapter.in.security.Permission;
import dk.helitrack.application.audit.AuditTrail;
import dk.helitrack.application.audit.AuditUnavailableException;
import dk.helitrack.application.live.AirspaceRegion;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.server.resource.authentication.BearerTokenAuthenticationToken;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.WebSocketHandlerDecorator;
import org.springframework.web.socket.handler.WebSocketHandlerDecoratorFactory;

/**
 * Lets nothing through a WebSocket without an access token (Sub-Task 3.6.1, {@code HT-SEC-01}).
 *
 * <p>The client sends the token in the header {@code Authorization} of its CONNECT frame. A
 * connection can last for hours, but the token does not. So the connection is closed when the token
 * ends. The client connects again with a new one, and gets what it has missed (Sub-Task 2.3.3).
 */
@Component
class StompTokenGuard
    implements ChannelInterceptor, WebSocketHandlerDecoratorFactory, DisposableBean {

  private static final Logger log = LoggerFactory.getLogger(StompTokenGuard.class);

  private static final String BEARER = "Bearer ";

  /** Each region in full. The broker would take a pattern such as /topic/** for all of them. */
  private static final Pattern DESTINATIONS = destinations();

  private final AuthenticationManager accessTokens;
  private final AuditTrail trail;
  private final Clock clock;
  private final Map<String, WebSocketSession> open = new ConcurrentHashMap<>();
  private final ScheduledExecutorService closer =
      Executors.newSingleThreadScheduledExecutor(
          Thread.ofPlatform().daemon().name("websocket-token-end").factory());

  StompTokenGuard(AuthenticationManager accessTokens, AuditTrail trail, Clock clock) {
    this.trail = Objects.requireNonNull(trail, "trail must not be null");
    this.accessTokens = Objects.requireNonNull(accessTokens, "accessTokens must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  private static Pattern destinations() {
    String region =
        Arrays.stream(AirspaceRegion.values())
            .map(each -> Pattern.quote(each.id()))
            .collect(Collectors.joining("|", "(restricted\\.)?airspace\\.(", ")"));
    return Pattern.compile(
        "/topic/" + region + "|/app/" + region + "/(snapshot|resume\\.\\d{1,18})");
  }

  @Override
  public Message<?> preSend(Message<?> message, MessageChannel channel) {
    StompHeaderAccessor frame =
        MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
    SimpMessageType type =
        frame == null ? SimpMessageType.OTHER : Objects.requireNonNull(frame.getMessageType());
    switch (type) {
      case CONNECT -> signIn(frame);
      case SUBSCRIBE -> {
        requireToken(message, frame);
        if (frame.getDestination() == null
            || !DESTINATIONS.matcher(frame.getDestination()).matches()) {
          throw new MessageDeliveryException(message, "There is no such destination");
        }
        // All destinations have live aircraft (Sub-Task 3.6.2).
        require(Permission.SEE_PICTURE, message, frame);
        // Some have the restricted ones, too (Sub-Task 3.6.3).
        if (frame.getDestination().contains("/restricted.")) {
          require(Permission.SEE_RESTRICTED, message, frame);
          recordView(message, frame);
        }
      }
      case UNSUBSCRIBE -> requireToken(message, frame);
      // The server sends one itself when a connection is lost.
      case DISCONNECT, HEARTBEAT -> {}
      // Above all MESSAGE: the broker would pass it on to all others, as if it came from here.
      default -> throw new MessageDeliveryException(message, "Clients can only subscribe");
    }
    return message;
  }

  private void signIn(StompHeaderAccessor frame) {
    String header = frame.getFirstNativeHeader("Authorization");
    if (header == null || !header.startsWith(BEARER)) {
      throw new MessageDeliveryException("An access token is required");
    }
    try {
      JwtAuthenticationToken user =
          (JwtAuthenticationToken)
              accessTokens.authenticate(
                  new BearerTokenAuthenticationToken(header.substring(BEARER.length())));
      frame.setUser(user);
      closeWhenOver(frame.getSessionId(), user);
    } catch (AuthenticationException ex) {
      log.info("A WebSocket was refused: {}", ex.getMessage());
      throw new MessageDeliveryException("The access token is not valid");
    }
  }

  private void closeWhenOver(String sessionId, JwtAuthenticationToken user) {
    Instant end = Objects.requireNonNull(user.getToken().getExpiresAt());
    closer.schedule(
        () -> close(sessionId),
        // One more, because toMillis rounds down, and the token would still be valid.
        Duration.between(clock.instant(), end).toMillis() + 1,
        TimeUnit.MILLISECONDS);
  }

  private void close(String sessionId) {
    WebSocketSession session = open.get(sessionId);
    if (session == null) {
      return;
    }
    try {
      session.close(CloseStatus.POLICY_VIOLATION.withReason("The access token has ended"));
    } catch (IOException ex) {
      log.debug("The WebSocket was closed already", ex);
    }
  }

  private static void requireToken(Message<?> message, StompHeaderAccessor frame) {
    if (!(frame.getUser() instanceof JwtAuthenticationToken)) {
      throw new MessageDeliveryException(message, "An access token is required");
    }
  }

  /** Once for the subscription, which ends with the token (Sub-Task 3.6.4, HT-SEC-02). */
  private void recordView(Message<?> message, StompHeaderAccessor frame) {
    Authentication user = (Authentication) Objects.requireNonNull(frame.getUser());
    try {
      trail.view(CurrentActor.of(user), "SUBSCRIBE " + frame.getDestination());
    } catch (AuditUnavailableException ex) {
      log.error("A subscription was refused, because it cannot be recorded", ex);
      throw new MessageDeliveryException(message, "The audit trail is not available");
    }
  }

  private static void require(
      Permission permission, Message<?> message, StompHeaderAccessor frame) {
    boolean allowed =
        ((JwtAuthenticationToken) Objects.requireNonNull(frame.getUser()))
            .getAuthorities().stream()
                .anyMatch(each -> permission.name().equals(each.getAuthority()));
    if (!allowed) {
      throw new MessageDeliveryException(message, "Your role does not allow this");
    }
  }

  @Override
  public WebSocketHandler decorate(WebSocketHandler handler) {
    return new WebSocketHandlerDecorator(handler) {
      @Override
      public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        open.put(session.getId(), session);
        super.afterConnectionEstablished(session);
      }

      @Override
      public void afterConnectionClosed(WebSocketSession session, CloseStatus status)
          throws Exception {
        open.remove(session.getId());
        super.afterConnectionClosed(session, status);
      }
    };
  }

  @Override
  public void destroy() {
    closer.shutdownNow();
  }
}
