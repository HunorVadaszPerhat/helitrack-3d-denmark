package dk.helitrack.adapter.in.websocket;

import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.adapter.in.security.TestSignIn;
import dk.helitrack.application.live.AirspaceRegion;
import dk.helitrack.application.live.LiveAirspacePicture;
import dk.helitrack.application.live.LiveTrackMessages.DeltaType;
import dk.helitrack.application.live.LiveTrackMessages.LiveTrackDelta;
import dk.helitrack.application.live.LiveTrackMessages.LiveTrackItem;
import dk.helitrack.application.live.LiveTrackMessages.LiveTrackSnapshot;
import dk.helitrack.domain.release.ReleaseLabel;
import java.lang.reflect.Type;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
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
 * End-to-end STOMP over WebSocket integration test for Sub-Task 2.3.1 (ADR-0008):
 *
 * <p>Proves that a client joining late mid-stream (subscribing to {@code
 * /topic/airspace.north-sea} + {@code /app/airspace.north-sea/snapshot} and replaying only deltas
 * with {@code sequence > snapshot.sequence}) converges on the exact same air picture and sequence
 * number as a client that subscribed from the start.
 */
@Testcontainers
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = {
      "spring.config.import=",
      "helitrack.simulator.feeder.enabled=false"
    })
class LivePictureStompConvergenceTest {

  private static final Logger log = LoggerFactory.getLogger(LivePictureStompConvergenceTest.class);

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
  @DisplayName(
      "2.3.1: Late-joining STOMP client converges on the exact same region picture as an early subscriber")
  void lateJoinerConvergesToSamePictureAsEarlySubscriber() throws Exception {
    String wsUrl = "ws://127.0.0.1:" + port + StompWebSocketConfiguration.WS_ENDPOINT;
    String region = AirspaceRegion.NORTH_SEA.id();
    Instant t0 = Instant.parse("2026-12-30T14:00:00Z");

    WebSocketStompClient stompClient = new WebSocketStompClient(new StandardWebSocketClient());
    stompClient.setMessageConverter(new JacksonJsonMessageConverter());

    // 1. Connect Client A (early subscriber) at sequence 0.
    StompSession sessionA =
        stompClient
            .connectAsync(
                wsUrl,
                new WebSocketHttpHeaders(),
                TestSignIn.stompHeaders(),
                new StompSessionHandlerAdapter() {})
            .get(10, TimeUnit.SECONDS);
    ClientPictureState clientA = new ClientPictureState(10L);
    subscribeRegion(sessionA, region, clientA);
    assertThat(clientA.awaitSnapshot(10, TimeUnit.SECONDS)).isTrue();
    assertThat(clientA.snapshotSequence()).isEqualTo(0L);

    // 2. Publish first 6 North Sea updates (seq 1..6) + 1 Zealand helicopter (must NOT enter north-sea).
    stompController.publishUpsert(offshoreTrack("458801", "SIMTYRA1", 55.52, 8.55, 1200.0, t0));
    stompController.publishUpsert(offshoreTrack("458802", "SIMTYRA2", 55.60, 7.40, 1500.0, t0.plusSeconds(1)));
    stompController.publishUpsert(offshoreTrack("458803", "SIMHORN1", 55.48, 7.84, 500.0, t0.plusSeconds(2)));
    // Zealand (Kastrup EKCH) — outside North Sea box; should NOT increment north-sea sequence.
    stompController.publishUpsert(offshoreTrack("458899", "SIMEKCH1", 55.62, 12.66, 900.0, t0.plusSeconds(3)));
    stompController.publishUpsert(offshoreTrack("458801", "SIMTYRA1", 55.55, 8.20, 1500.0, t0.plusSeconds(4)));
    stompController.publishUpsert(offshoreTrack("458804", "SIMSIRI1", 56.48, 4.91, 1400.0, t0.plusSeconds(5)));
    stompController.publishRemove("458803:sim-north-sea"); // seq 6 in north-sea

    // 3. Connect Client B (late joiner) mid-stream while updates 7..10 follow.
    StompSession sessionB =
        stompClient
            .connectAsync(
                wsUrl,
                new WebSocketHttpHeaders(),
                TestSignIn.stompHeaders(),
                new StompSessionHandlerAdapter() {})
            .get(10, TimeUnit.SECONDS);
    ClientPictureState clientB = new ClientPictureState(10L);
    subscribeRegion(sessionB, region, clientB);
    assertThat(clientB.awaitSnapshot(10, TimeUnit.SECONDS)).isTrue();
    assertThat(clientB.snapshotSequence()).isEqualTo(6L);

    // 4. Stream remaining updates (seq 7..10 in north-sea) to BOTH clients.
    stompController.publishUpsert(offshoreTrack("458801", "SIMTYRA1", 55.62, 7.10, 1500.0, t0.plusSeconds(10)));
    stompController.publishUpsert(offshoreTrack("458802", "SIMTYRA2", 55.70, 6.20, 1450.0, t0.plusSeconds(11)));
    stompController.publishUpsert(offshoreTrack("458805", "SIMHALF1", 55.54, 5.09, 1000.0, t0.plusSeconds(12)));
    stompController.publishRemove("458804:sim-north-sea"); // seq 10 in north-sea

    assertThat(clientA.awaitTargetSequence(10, TimeUnit.SECONDS)).isTrue();
    assertThat(clientB.awaitTargetSequence(10, TimeUnit.SECONDS)).isTrue();

    sessionA.disconnect();
    sessionB.disconnect();
    stompClient.stop();

    Map<String, LiveTrackItem> pictureA = clientA.convergedPicture();
    Map<String, LiveTrackItem> pictureB = clientB.convergedPicture();

    log.info(
        "2.3.1 STOMP convergence: clientA(snapshotSeq={}, finalSeq={}, tracks={}), clientB(snapshotSeq={}, finalSeq={}, tracks={})",
        clientA.snapshotSequence(),
        clientA.finalSequence(),
        pictureA.keySet(),
        clientB.snapshotSequence(),
        clientB.finalSequence(),
        pictureB.keySet());

    assertThat(clientA.finalSequence()).isEqualTo(10L);
    assertThat(clientB.finalSequence()).isEqualTo(10L);
    assertThat(pictureB).isEqualTo(pictureA);
    assertThat(pictureB.keySet())
        .containsExactlyInAnyOrder(
            "458801:sim-north-sea", "458802:sim-north-sea", "458805:sim-north-sea");
  }

  private static void subscribeRegion(
      StompSession session, String region, ClientPictureState state) {
    // Subscribe to delta topic FIRST so no change between snapshot and stream can be missed.
    session.subscribe(
        LiveAirspaceStompController.deltaDestination(ReleaseLabel.OPEN, region),
        new StompFrameHandler() {
          @Override
          public Type getPayloadType(StompHeaders headers) {
            return LiveTrackDelta.class;
          }

          @Override
          public void handleFrame(StompHeaders headers, Object payload) {
            state.onDelta((LiveTrackDelta) payload);
          }
        });

    // Then subscribe to @SubscribeMapping snapshot endpoint.
    session.subscribe(
        LiveAirspaceStompController.snapshotDestination(region),
        new StompFrameHandler() {
          @Override
          public Type getPayloadType(StompHeaders headers) {
            return LiveTrackSnapshot.class;
          }

          @Override
          public void handleFrame(StompHeaders headers, Object payload) {
            state.onSnapshot((LiveTrackSnapshot) payload);
          }
        });
  }

  private static LiveTrackItem offshoreTrack(
      String icao24, String callsign, double lat, double lon, double altFt, Instant ts) {
    return new LiveTrackItem(
        icao24 + ":sim-north-sea",
        icao24,
        "sim-north-sea",
        "SIMULATED",
        callsign,
        lat,
        lon,
        altFt,
        altFt + 120.0,
        130.0,
        276.0,
        ts,
        ts.plusMillis(100), ReleaseLabel.OPEN);
  }

  /** Reference client-side snapshot + strict sequential numbered-delta convergence state machine. */
  private static final class ClientPictureState {
    private final long targetSequence;
    private final CountDownLatch snapshotLatch = new CountDownLatch(1);
    private final CountDownLatch targetLatch = new CountDownLatch(1);
    private final Map<String, LiveTrackItem> tracks = new LinkedHashMap<>();
    private final java.util.TreeMap<Long, LiveTrackDelta> pendingDeltas = new java.util.TreeMap<>();
    private boolean snapshotApplied = false;
    private long snapshotSeq = -1L;
    private long currentSeq = 0L;

    ClientPictureState(long targetSequence) {
      this.targetSequence = targetSequence;
    }

    synchronized void onSnapshot(LiveTrackSnapshot snapshot) {
      tracks.clear();
      for (LiveTrackItem item : snapshot.tracks()) {
        tracks.put(item.trackKey(), item);
      }
      snapshotSeq = snapshot.sequence();
      currentSeq = snapshot.sequence();
      snapshotApplied = true;
      drainContiguousPending();
      snapshotLatch.countDown();
      if (currentSeq >= targetSequence) {
        targetLatch.countDown();
      }
    }

    synchronized void onDelta(LiveTrackDelta delta) {
      if (!snapshotApplied || delta.sequence() > currentSeq + 1L) {
        pendingDeltas.put(delta.sequence(), delta);
        return;
      }
      if (delta.sequence() == currentSeq + 1L) {
        applyDelta(delta);
        drainContiguousPending();
      }
      if (currentSeq >= targetSequence) {
        targetLatch.countDown();
      }
    }

    private void drainContiguousPending() {
      pendingDeltas.headMap(currentSeq, true).clear();
      while (pendingDeltas.containsKey(currentSeq + 1L)) {
        LiveTrackDelta next = pendingDeltas.remove(currentSeq + 1L);
        applyDelta(next);
      }
    }

    private void applyDelta(LiveTrackDelta delta) {
      if (delta.type() == DeltaType.UPSERT && delta.track() != null) {
        tracks.put(delta.trackKey(), delta.track());
      } else if (delta.type() == DeltaType.REMOVE) {
        tracks.remove(delta.trackKey());
      }
      currentSeq = delta.sequence();
    }

    boolean awaitSnapshot(long timeout, TimeUnit unit) throws InterruptedException {
      return snapshotLatch.await(timeout, unit);
    }

    boolean awaitTargetSequence(long timeout, TimeUnit unit) throws InterruptedException {
      return targetLatch.await(timeout, unit);
    }

    synchronized long snapshotSequence() {
      return snapshotSeq;
    }

    synchronized long finalSequence() {
      return currentSeq;
    }

    synchronized Map<String, LiveTrackItem> convergedPicture() {
      return Map.copyOf(tracks);
    }
  }
}
