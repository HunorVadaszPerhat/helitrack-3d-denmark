package dk.helitrack.adapter.in.websocket;

import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.adapter.in.security.TestSignIn;
import dk.helitrack.application.live.AirspaceRegion;
import dk.helitrack.application.live.LiveAirspacePicture;
import dk.helitrack.application.live.LiveTrackMessages.DeltaType;
import dk.helitrack.application.live.LiveTrackMessages.LiveResumeResponse;
import dk.helitrack.application.live.LiveTrackMessages.LiveTrackDelta;
import dk.helitrack.application.live.LiveTrackMessages.LiveTrackItem;
import dk.helitrack.application.live.LiveTrackMessages.LiveTrackSnapshot;
import dk.helitrack.application.live.LiveTrackMessages.ResumeMode;
import dk.helitrack.domain.release.ReleaseLabel;
import java.lang.reflect.Type;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.messaging.converter.JacksonJsonMessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * End-to-end STOMP over WebSocket reconnect &amp; gap-recovery test for Sub-Task 2.3.3 and
 * requirement {@code HT-LIV-03}:
 *
 * <blockquote>
 * "The system shall restore a complete picture after a reconnect without a page reload."
 * </blockquote>
 *
 * <p>Verifies both recovery paths over real STOMP WebSockets with heartbeats enabled:
 * <ol>
 *   <li><b>Fast delta resume:</b> After a simulated 30 s network cut, reconnecting with {@code
 *       /app/airspace.north-sea/resume.{lastSeq}} replays exact missing deltas and restores every
 *       aircraft with zero gaps.
 *   <li><b>Snapshot fallback:</b> When the client's sequence is outside the replay window (or the
 *       server restarted), {@code resume} automatically returns a fresh {@code SNAPSHOT}.
 * </ol>
 */
@Testcontainers
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = {
      "spring.config.import=",
      "helitrack.simulator.feeder.enabled=false"
    })
class LivePictureReconnectRecoveryTest {

  private static final Logger log = LoggerFactory.getLogger(LivePictureReconnectRecoveryTest.class);

  private static final DockerImageName POSTGIS_IMAGE =
      DockerImageName.parse("postgis/postgis:17-3.7").asCompatibleSubstituteFor("postgres");

  @Container
  static final PostgreSQLContainer POSTGRES =
      new PostgreSQLContainer(POSTGIS_IMAGE)
          .withDatabaseName("helitrack")
          .withUsername("helitrack_owner")
          .withPassword("testcontainers-ephemeral-only");

  @DynamicPropertySource
  static void registerDataSourceProperties(DynamicPropertyRegistry registry) {
    registry.add(
        "spring.datasource.url",
        () -> POSTGRES.getJdbcUrl() + "&currentSchema=helitrack,public");
    registry.add("spring.datasource.username", POSTGRES::getUsername);
    registry.add("spring.datasource.password", POSTGRES::getPassword);
    registry.add("spring.flyway.user", POSTGRES::getUsername);
    registry.add("spring.flyway.password", POSTGRES::getPassword);
    registry.add("spring.flyway.create-schemas", () -> "true");
    TestSignIn.register(registry);
  }

  @LocalServerPort private int port;
  @Autowired private LiveAirspacePicture picture;
  @Autowired private LiveAirspaceStompController stompController;

  @BeforeEach
  void resetPicture() {
    picture.clear();
  }

  @Test
  @Tag("HT-LIV-03")
  @DisplayName(
      "HT-LIV-03: After a 30 s network cut, reconnect repairs the complete picture via delta resume or snapshot fallback")
  void reconnectAfterNetworkCutRepairsPictureWithNoMissingAircraft() throws Exception {
    String wsUrl = "ws://127.0.0.1:" + port + StompWebSocketConfiguration.WS_ENDPOINT;
    String region = AirspaceRegion.NORTH_SEA.id();
    Instant t0 = Instant.parse("2026-12-30T16:30:00Z");

    ThreadPoolTaskScheduler clientScheduler = new ThreadPoolTaskScheduler();
    clientScheduler.setPoolSize(1);
    clientScheduler.initialize();

    WebSocketStompClient stompClient = new WebSocketStompClient(new StandardWebSocketClient());
    stompClient.setMessageConverter(new JacksonJsonMessageConverter());
    stompClient.setTaskScheduler(clientScheduler);
    stompClient.setDefaultHeartbeat(new long[] {4_000L, 4_000L});

    Map<String, LiveTrackItem> clientTracks = new LinkedHashMap<>();
    long lastSeenSequence;

    try {
      // 1. Initial connection: publish 3 aircraft (seq 1..3), subscribe snapshot.
      stompController.publishUpsert(track("458801", "SIMTYRA1", 55.52, 8.55, 1200.0, t0));
      stompController.publishUpsert(track("458802", "SIMTYRA2", 55.60, 7.40, 1500.0, t0.plusSeconds(1)));
      stompController.publishUpsert(track("458803", "SIMHORN1", 55.48, 7.84, 500.0, t0.plusSeconds(2)));

      StompSession session1 =
          stompClient.connectAsync(
                wsUrl,
                new WebSocketHttpHeaders(),
                TestSignIn.stompHeaders(),
                new StompSessionHandlerAdapter() {}).get(10, TimeUnit.SECONDS);

      CompletableFuture<LiveTrackSnapshot> initialSnapshotFuture = new CompletableFuture<>();
      session1.subscribe(
          LiveAirspaceStompController.snapshotDestination(region),
          singleFrameHandler(LiveTrackSnapshot.class, initialSnapshotFuture));

      LiveTrackSnapshot initialSnapshot = initialSnapshotFuture.get(10, TimeUnit.SECONDS);
      for (LiveTrackItem item : initialSnapshot.tracks()) {
        clientTracks.put(item.trackKey(), item);
      }
      lastSeenSequence = initialSnapshot.sequence();
      assertThat(lastSeenSequence).isEqualTo(3L);
      assertThat(clientTracks).hasSize(3);

      // 2. Simulate a 30-second network cut: disconnect session1 while 6 more changes happen (seq 4..9).
      session1.disconnect();
      Instant tCutEnd = t0.plusSeconds(30);
      stompController.publishUpsert(track("458801", "SIMTYRA1", 55.58, 7.90, 1500.0, t0.plusSeconds(10)));
      stompController.publishUpsert(track("458804", "SIMSIRI1", 56.48, 4.91, 1400.0, t0.plusSeconds(15)));
      stompController.publishUpsert(track("458805", "SIMHALF1", 55.54, 5.09, 1000.0, t0.plusSeconds(20)));
      stompController.publishRemove("458803:sim-reconnect");
      stompController.publishUpsert(track("458802", "SIMTYRA2", 55.68, 6.50, 1450.0, tCutEnd));

      // 3. Reconnect (without page reload) and resume from lastSeenSequence = 3.
      StompSession session2 =
          stompClient.connectAsync(
                wsUrl,
                new WebSocketHttpHeaders(),
                TestSignIn.stompHeaders(),
                new StompSessionHandlerAdapter() {}).get(10, TimeUnit.SECONDS);

      CompletableFuture<LiveResumeResponse> deltaResumeFuture = new CompletableFuture<>();
      session2.subscribe(
          LiveAirspaceStompController.resumeDestination(region, lastSeenSequence),
          singleFrameHandler(LiveResumeResponse.class, deltaResumeFuture));

      LiveResumeResponse deltaResume = deltaResumeFuture.get(10, TimeUnit.SECONDS);
      assertThat(deltaResume.mode()).isEqualTo(ResumeMode.DELTAS);
      assertThat(deltaResume.deltas()).hasSize(5);

      for (LiveTrackDelta delta : deltaResume.deltas()) {
        if (delta.type() == DeltaType.UPSERT && delta.track() != null) {
          clientTracks.put(delta.trackKey(), delta.track());
        } else if (delta.type() == DeltaType.REMOVE) {
          clientTracks.remove(delta.trackKey());
        }
        lastSeenSequence = delta.sequence();
      }

      LiveTrackSnapshot authoritative = picture.snapshot(ReleaseLabel.OPEN, AirspaceRegion.NORTH_SEA);
      Map<String, LiveTrackItem> expectedTracks = new LinkedHashMap<>();
      for (LiveTrackItem item : authoritative.tracks()) {
        expectedTracks.put(item.trackKey(), item);
      }

      assertThat(lastSeenSequence).isEqualTo(authoritative.sequence());
      assertThat(clientTracks)
          .as("Client picture must match authoritative server picture with zero missing aircraft")
          .isEqualTo(expectedTracks);

      // 4. Verify snapshot fallback when client sequence is stale/ahead (e.g. after server restart).
      CompletableFuture<LiveResumeResponse> fallbackFuture = new CompletableFuture<>();
      session2.subscribe(
          LiveAirspaceStompController.resumeDestination(region, 999L),
          singleFrameHandler(LiveResumeResponse.class, fallbackFuture));

      LiveResumeResponse fallback = fallbackFuture.get(10, TimeUnit.SECONDS);
      assertThat(fallback.mode()).isEqualTo(ResumeMode.SNAPSHOT);
      assertThat(fallback.snapshot()).isNotNull();
      assertThat(fallback.snapshot().tracks()).containsExactlyElementsOf(authoritative.tracks());

      log.info(
          "HT-LIV-03 reconnect recovery: deltaResume={} deltas -> seq={} ({} tracks), snapshotFallback={} tracks",
          deltaResume.deltas().size(),
          lastSeenSequence,
          clientTracks.size(),
          fallback.snapshot().tracks().size());

      session2.disconnect();
    } finally {
      stompClient.stop();
      clientScheduler.shutdown();
    }
  }

  private static <T> StompFrameHandler singleFrameHandler(
      Class<T> type, CompletableFuture<T> target) {
    return new StompFrameHandler() {
      @Override
      public Type getPayloadType(StompHeaders headers) {
        return type;
      }

      @Override
      @SuppressWarnings("unchecked")
      public void handleFrame(StompHeaders headers, Object payload) {
        target.complete((T) payload);
      }
    };
  }

  private static LiveTrackItem track(
      String icao24, String callsign, double lat, double lon, double altFt, Instant ts) {
    return new LiveTrackItem(
        icao24 + ":sim-reconnect",
        icao24,
        "sim-reconnect",
        "SIMULATED",
        callsign,
        lat,
        lon,
        altFt,
        altFt + 120.0,
        130.0,
        276.0,
        ts,
        ts.plusMillis(80), ReleaseLabel.OPEN);
  }
}
