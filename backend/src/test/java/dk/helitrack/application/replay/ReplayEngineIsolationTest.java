package dk.helitrack.application.replay;

import static dk.helitrack.domain.release.ReleaseLabel.OPEN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dk.helitrack.domain.release.ReleaseLabel;
import dk.helitrack.domain.replay.RecordedEventType;
import dk.helitrack.domain.replay.RecordedSurveillanceEvent;
import dk.helitrack.domain.replay.ReplayChannelGuard;
import dk.helitrack.domain.replay.ReplayEnvelope;
import dk.helitrack.domain.replay.ReplayIsolationViolationException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Verification tests for Sub-Task 3.1.1 (Replay engine: isolated sessions with own clock,
 * structural proof that replay data cannot reach any live destination, and {@code HT-RPL-01}
 * alert order & relative timing within 100 ms).
 */
class ReplayEngineIsolationTest {

  private static final Instant T0 = Instant.parse("2026-12-29T08:00:00Z");

  @Test
  @DisplayName("3.1.1: proves replay data cannot reach any live STOMP or Kafka destination")
  void replayDataCannotReachLiveDestination() {
    List<String> liveSink = new ArrayList<>();
    List<ReplayEnvelope> replaySink = new ArrayList<>();

    ReplayPublisher router =
        (destination, envelope) -> {
          if (destination.startsWith("/topic/replay/")) {
            replaySink.add(envelope);
          } else {
            liveSink.add(destination);
          }
        };

    GuardedReplayPublisher guarded = new GuardedReplayPublisher(router);

    // Every known live operational destination must be structurally blocked.
    List<String> forbiddenDestinations =
        List.of(
            "/topic/live/tracks",
            "/topic/airspace/denmark",
            "/topic/tracks/458101",
            "/topic/alerts/live",
            "surveillance.raw",
            "track.state",
            "alert.event",
            "/topic/replay/../live/tracks",
            "/topic/replay/");

    RecordedSurveillanceEvent sample =
        new RecordedSurveillanceEvent(
            "evt-1",
            RecordedEventType.POSITION_REPORT,
            T0.plusSeconds(5),
            "458101",
            "{\"lat\":55.6,\"lon\":12.6}",
            "helitrack-simulator",
            OPEN);

    ReplayEnvelope validEnvelope =
        new ReplayEnvelope(
            "rpl-test0001",
            "/topic/replay/rpl-test0001",
            true,
            T0.plusSeconds(5),
            T0.plusSeconds(5),
            5000L,
            sample);

    for (String liveDest : forbiddenDestinations) {
      assertThatThrownBy(() -> ReplayChannelGuard.assertReplayOnlyDestination(liveDest))
          .isInstanceOf(ReplayIsolationViolationException.class);
      assertThatThrownBy(() -> guarded.publish(liveDest, validEnvelope))
          .isInstanceOf(ReplayIsolationViolationException.class);
    }

    // Live sink received ZERO messages across all forbidden attempts.
    assertThat(liveSink).isEmpty();

    // ReplayEnvelope itself refuses replay=false.
    assertThatThrownBy(
            () ->
                new ReplayEnvelope(
                    "rpl-test0001",
                    "/topic/replay/rpl-test0001",
                    false,
                    T0,
                    T0,
                    0L,
                    sample))
        .isInstanceOf(ReplayIsolationViolationException.class);
  }

  @Test
  @Tag("HT-RPL-01")
  @DisplayName(
      "HT-RPL-01 / 3.1.1: isolated replay session reproduces recorded alerts in exact order and within 100 ms of original relative times")
  void isolatedSessionReproducesAlertsInOrderAndWithinHundredMilliseconds() {
    InMemoryRecordedEventStore store = new InMemoryRecordedEventStore();
    store.record(
        new RecordedSurveillanceEvent(
            "pos-1",
            RecordedEventType.POSITION_REPORT,
            T0.plusMillis(0),
            "458101",
            "{}",
            "sim",
            OPEN));
    store.record(
        new RecordedSurveillanceEvent(
            "alt-1",
            RecordedEventType.ALERT_EVENT,
            T0.plusMillis(1200),
            "ALT-001",
            "{\"type\":\"AIRSPACE_APPROACHING\"}",
            "alert-engine",
            OPEN));
    store.record(
        new RecordedSurveillanceEvent(
            "alt-2",
            RecordedEventType.ALERT_EVENT,
            T0.plusMillis(3750),
            "ALT-002",
            "{\"type\":\"AIRSPACE_ENTERED\"}",
            "alert-engine",
            OPEN));
    store.record(
        new RecordedSurveillanceEvent(
            "alt-3",
            RecordedEventType.ALERT_EVENT,
            T0.plusMillis(9400),
            "ALT-003",
            "{\"type\":\"AIRSPACE_EXITED\"}",
            "alert-engine",
            OPEN));

    List<String> publishedDestinations = new ArrayList<>();
    List<ReplayEnvelope> publishedEnvelopes = new ArrayList<>();
    ReplayEngineService engine =
        new ReplayEngineService(
            store,
            (dest, env) -> {
              publishedDestinations.add(dest);
              publishedEnvelopes.add(env);
            });

    ReplaySession session = engine.openSession(T0, T0.plusSeconds(15), ReleaseLabel.RESTRICTED);
    assertThat(session.destination()).startsWith("/topic/replay/");
    assertThat(session.clock().currentTime()).isEqualTo(T0);

    List<ReplayEnvelope> emitted = session.publishAll();
    assertThat(emitted).hasSize(4);
    assertThat(publishedDestinations).allMatch(d -> d.equals(session.destination()));
    assertThat(publishedEnvelopes).allMatch(ReplayEnvelope::replay);

    List<ReplayEnvelope> replayedAlerts =
        publishedEnvelopes.stream()
            .filter(e -> e.event().type() == RecordedEventType.ALERT_EVENT)
            .toList();

    assertThat(replayedAlerts)
        .extracting(e -> e.event().eventId())
        .containsExactly("alt-1", "alt-2", "alt-3");

    long[] expectedRelativeMs = {1200L, 3750L, 9400L};
    for (int i = 0; i < expectedRelativeMs.length; i++) {
      long diffMs = Math.abs(replayedAlerts.get(i).relativeOffsetMillis() - expectedRelativeMs[i]);
      assertThat(diffMs).isLessThanOrEqualTo(100L);
    }
  }

  @Test
  @DisplayName("3.6.3: a replay has only what its viewer may see, and its counts do not tell more")
  void replayIsReleased() {
    InMemoryRecordedEventStore store = new InMemoryRecordedEventStore();
    store.record(
        new RecordedSurveillanceEvent(
            "alt-1", RecordedEventType.ALERT_EVENT, T0, "458801", "{}", "sim", OPEN));
    store.record(
        new RecordedSurveillanceEvent(
            "alt-2",
            RecordedEventType.ALERT_EVENT,
            T0.plusSeconds(1),
            "458806",
            "{}",
            "sim",
            ReleaseLabel.RESTRICTED));
    List<ReplayEnvelope> published = new ArrayList<>();
    ReplayEngineService engine =
        new ReplayEngineService(store, (destination, envelope) -> published.add(envelope));

    ReplaySession open = engine.openSession(T0, T0.plusSeconds(5), OPEN);
    open.publishAll();
    assertThat(published).extracting(each -> each.event().eventId()).containsExactly("alt-1");
    assertThat(open.totalEvents()).isEqualTo(1);
    assertThat(open.totalAlerts()).isEqualTo(1);
    assertThat(open.label()).isEqualTo(OPEN);

    ReplaySession all = engine.openSession(T0, T0.plusSeconds(5), ReleaseLabel.RESTRICTED);
    assertThat(all.totalEvents()).isEqualTo(2);
    assertThat(all.label()).isEqualTo(ReleaseLabel.RESTRICTED);
    // Somebody else's session is not a way around it.
    assertThat(engine.getSession(all.sessionId(), OPEN)).isEmpty();
    assertThat(engine.getSession(all.sessionId(), ReleaseLabel.RESTRICTED)).contains(all);
    assertThat(engine.getSession(open.sessionId(), ReleaseLabel.RESTRICTED)).contains(open);
    assertThatThrownBy(
            () ->
                new ReplaySession(
                    "rpl-x",
                    T0,
                    T0.plusSeconds(5),
                    all.recordedEvents(),
                    OPEN,
                    (destination, envelope) -> {}))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("above the clearance");
  }

  private static final class InMemoryRecordedEventStore implements RecordedEventStore {
    private final List<RecordedSurveillanceEvent> events = new ArrayList<>();

    @Override
    public void record(RecordedSurveillanceEvent event) {
      events.add(event);
    }

    @Override
    public List<RecordedSurveillanceEvent> findByTimeRange(
        Instant fromInclusive, Instant toExclusive) {
      return events.stream()
          .filter(
              e ->
                  !e.occurredAt().isBefore(fromInclusive)
                      && e.occurredAt().isBefore(toExclusive))
          .sorted(
              Comparator.comparing(RecordedSurveillanceEvent::occurredAt)
                  .thenComparing(RecordedSurveillanceEvent::eventId))
          .toList();
    }
  }
}
