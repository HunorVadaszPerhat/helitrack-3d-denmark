package dk.helitrack.adapter.in.websocket;

import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

/**
 * STOMP over WebSocket broker configuration (Sub-Task 2.3.1, ADR-0008).
 *
 * <ul>
 *   <li>WebSocket handshake endpoint: {@code /ws/airspace} (localhost-only until Feature 3.6).
 *   <li>Broker topic prefix: {@code /topic} (per-region deltas at {@code /topic/airspace.{region}}).
 *   <li>Application destination prefix: {@code /app} (snapshot-on-subscribe at {@code
 *       /app/airspace.{region}/snapshot}).
 * </ul>
 */
@Configuration
@EnableWebSocketMessageBroker
public class StompWebSocketConfiguration implements WebSocketMessageBrokerConfigurer {

  public static final String WS_ENDPOINT = "/ws/airspace";

  @Override
  public void configureMessageBroker(MessageBrokerRegistry registry) {
    registry.enableSimpleBroker("/topic");
    registry.setApplicationDestinationPrefixes("/app");
    registry.setPreservePublishOrder(true);
  }

  @Override
  public void registerStompEndpoints(StompEndpointRegistry registry) {
    registry
        .addEndpoint(WS_ENDPOINT)
        .setAllowedOriginPatterns("http://localhost:*", "http://127.0.0.1:*");
  }
}
