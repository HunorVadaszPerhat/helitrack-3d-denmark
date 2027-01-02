package dk.helitrack.adapter.in.websocket;

import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;

/**
 * STOMP over WebSocket broker configuration (Sub-Tasks 2.3.1 &amp; 2.3.2, ADR-0008).
 *
 * <ul>
 *   <li>WebSocket handshake endpoint: {@code /ws/airspace}. {@link StompTokenGuard} checks what
 *       comes through it.
 *   <li>Broker topic prefix: {@code /topic} (per-region deltas at {@code /topic/airspace.{region}}).
 *   <li>Application destination prefix: {@code /app} (snapshot-on-subscribe at {@code
 *       /app/airspace.{region}/snapshot}).
 *   <li>Bounded outbound transport limits ({@code 10 s} send timeout, {@code 512 kB} per-session
 *       buffer cap) prevent slow or stalled clients from consuming server memory.
 * </ul>
 */
@Configuration
@EnableWebSocketMessageBroker
public class StompWebSocketConfiguration implements WebSocketMessageBrokerConfigurer {

  public static final String WS_ENDPOINT = "/ws/airspace";

  static final int TIME_TO_SIGN_IN_MS = 10_000;

  /** Hard per-session outbound write timeout (10 s) before closing a stalled socket. */
  public static final int SEND_TIME_LIMIT_MS = 10_000;

  /** Hard per-session outbound buffer limit (512 kB) so server memory stays flat. */
  public static final int SEND_BUFFER_SIZE_LIMIT_BYTES = 512 * 1024;

  /** Maximum inbound STOMP message size (128 kB). */
  public static final int MESSAGE_SIZE_LIMIT_BYTES = 128 * 1024;

  /** STOMP heartbeat interval in milliseconds (server-to-client & client-to-server). */
  public static final long HEARTBEAT_INTERVAL_MS = 4_000L;

  private final StompTokenGuard guard;

  public StompWebSocketConfiguration(StompTokenGuard guard) {
    this.guard = guard;
  }

  @Override
  public void configureClientInboundChannel(ChannelRegistration registration) {
    registration.interceptors(guard);
  }

  @Override
  public void configureMessageBroker(MessageBrokerRegistry registry) {
    org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler heartbeatScheduler =
        new org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler();
    heartbeatScheduler.setPoolSize(1);
    heartbeatScheduler.setThreadNamePrefix("stomp-heartbeat-");
    heartbeatScheduler.initialize();

    registry
        .enableSimpleBroker("/topic")
        .setHeartbeatValue(new long[] {HEARTBEAT_INTERVAL_MS, HEARTBEAT_INTERVAL_MS})
        .setTaskScheduler(heartbeatScheduler);
    registry.setApplicationDestinationPrefixes("/app");
    registry.setPreservePublishOrder(true);
  }

  @Override
  public void registerStompEndpoints(StompEndpointRegistry registry) {
    registry
        .addEndpoint(WS_ENDPOINT)
        .setAllowedOriginPatterns("http://localhost:*", "http://127.0.0.1:*");
  }

  @Override
  public void configureWebSocketTransport(WebSocketTransportRegistration registry) {
    registry
        .addDecoratorFactory(guard)
        // Who has not said anything until then did not want to sign in.
        .setTimeToFirstMessage(TIME_TO_SIGN_IN_MS)
        .setSendTimeLimit(SEND_TIME_LIMIT_MS)
        .setSendBufferSizeLimit(SEND_BUFFER_SIZE_LIMIT_BYTES)
        .setMessageSizeLimit(MESSAGE_SIZE_LIMIT_BYTES);
  }
}
