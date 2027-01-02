package dk.helitrack.adapter.in.websocket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import dk.helitrack.application.audit.AuditTrail;
import dk.helitrack.application.audit.AuditUnavailableException;
import dk.helitrack.domain.audit.Actor;
import java.time.Clock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class StompTokenGuardTest {

  @Test
  @DisplayName("3.6.4, HT-SEC-02: no restricted live picture if it cannot be recorded")
  void refused() {
    AuditTrail trail = mock();
    StompTokenGuard guard = new StompTokenGuard(mock(), trail, Clock.systemUTC());
    StompHeaderAccessor frame = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
    frame.setDestination("/topic/restricted.airspace.denmark");
    frame.setSubscriptionId("1");
    frame.setUser(
        new JwtAuthenticationToken(
            Jwt.withTokenValue("x").header("alg", "x").subject("op-7").build(),
            AuthorityUtils.createAuthorityList("OPERATOR", "SEE_PICTURE", "SEE_RESTRICTED")));
    frame.setLeaveMutable(true);
    Message<byte[]> message =
        MessageBuilder.createMessage(new byte[0], frame.getMessageHeaders());

    assertThat(guard.preSend(message, mock())).isNotNull();
    verify(trail)
        .view(new Actor("op-7", "OPERATOR"), "SUBSCRIBE /topic/restricted.airspace.denmark");

    doThrow(new AuditUnavailableException("away", null)).when(trail).view(any(), any());
    assertThatThrownBy(() -> guard.preSend(message, mock()))
        .isInstanceOf(MessageDeliveryException.class)
        .hasMessageContaining("audit trail is not available");
  }
}
