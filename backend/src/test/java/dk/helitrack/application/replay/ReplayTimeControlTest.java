package dk.helitrack.application.replay;

import static dk.helitrack.domain.release.ReleaseLabel.OPEN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dk.helitrack.domain.replay.RecordedEventType;
import dk.helitrack.domain.replay.RecordedSurveillanceEvent;
import dk.helitrack.domain.replay.ReplayClock;
import dk.helitrack.domain.replay.ReplayScrubSnapshot;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Verification tests for Sub-Task 3.1.2 (Time control: play, pause, 0.5x to 60x, scrub anywhere in
 * six hours within 500 ms, and jump to the next alert).
 */
class ReplayTimeControlTest {

  private static final Instant T0 = Instant.parse("2026-12-29T06:00:00Z");
  private static final Duration SIX_HOURS = Duration.ofHours(6);

  @Test
  @DisplayName("3.1.2: play, pause, and 0.5x-60x speed control scale virtual clock and reject out-of-range speeds")
  void playbackSpeedAndPauseControl() {
    ReplaySession session =
        new ReplaySession("rpl-speed-01", T0, T0.plus(SIX_HOURS), List.of(), OPEN, (dest, env) -> {});

    assertThat(session.clock().isPaused()).isTrue();
    assertThat(session.clock().playbackSpeed()).isEqualTo(1.0);

    // 0.5x slow-motion playback
    session.play(0.5);
    assertThat(session.clock().isPaused()).isFalse();
    assertThat(session.clock().playbackSpeed()).isEqualTo(0.5);
    Instant afterSlowStep = session.clock().stepBy(Duration.ofSeconds(10));
    assertThat(afterSlowStep).isEqualTo(T0.plusSeconds(5));

    // 60x fast-forward playback
    session.setSpeed(60.0);
    assertThat(session.clock().playbackSpeed()).isEqualTo(60.0);
    Instant afterFastStep = session.clock().stepBy(Duration.ofSeconds(10));
    assertThat(afterFastStep).isEqualTo(T0.plusSeconds(605));

    // Pause and resume at current speed
    session.pause();
    assertThat(session.clock().isPaused()).isTrue();
    session.clock().play();
    assertThat(session.clock().isPaused()).isFalse();
    assertThat(session.clock().playbackSpeed()).isEqualTo(60.0);

    // Out-of-range and non-finite speeds are rejected
    for (double invalid : new double[] {0.0, 0.49, -1.0, 60.01, Double.NaN, Double.POSITIVE_INFINITY}) {
      assertThatThrownBy(() -> session.setSpeed(invalid))
          .isInstanceOf(IllegalArgumentException.class);
      assertThatThrownBy(() -> session.play(invalid))
          .isInstanceOf(IllegalArgumentException.class);
    }

    assertThat(ReplayClock.MIN_PLAYBACK_SPEED).isEqualTo(0.5);
    assertThat(ReplayClock.MAX_PLAYBACK_SPEED).isEqualTo(60.0);
  }

  @Test
  @DisplayName("3.1.2: jumpToNextAlert steps through alerts across 6 hours and returns empty after the last alert")
  void jumpToNextAlertStepsThroughRecordedAlerts() {
    List<Instant> alertTimes =
        List.of(
            T0.plus(Duration.ofMinutes(15)),
            T0.plus(Duration.ofMinutes(90)),
            T0.plus(Duration.ofMinutes(225)),
            T0.plus(Duration.ofMinutes(350)));

    List<RecordedSurveillanceEvent> events = new ArrayList<>();
    events.add(
        new RecordedSurveillanceEvent(
            "pos-0",
            RecordedEventType.POSITION_REPORT,
            T0.plusSeconds(2),
            "458101",
            "{}",
            "sim",
            OPEN));
    for (int i = 0; i < alertTimes.size(); i++) {
      events.add(
          new RecordedSurveillanceEvent(
              "alt-" + i,
              RecordedEventType.ALERT_EVENT,
              alertTimes.get(i),
              "ALT-" + i,
              "{\"severity\":\"WARNING\"}",
              "alert-engine",
              OPEN));
    }

    ReplaySession session =
        new ReplaySession("rpl-alerts-01", T0, T0.plus(SIX_HOURS), events, OPEN, (dest, env) -> {});

    assertThat(session.totalAlerts()).isEqualTo(4);

    for (int i = 0; i < alertTimes.size(); i++) {
      Optional<ReplayScrubSnapshot> jumped = session.jumpToNextAlert();
      assertThat(jumped).isPresent();
      ReplayScrubSnapshot snap = jumped.orElseThrow();
      assertThat(snap.clockTime()).isEqualTo(alertTimes.get(i));
      assertThat(snap.alertsUpToTime()).hasSize(i + 1);
      assertThat(snap.latestPositionBySubject()).containsKey("458101");
      assertThat(snap.replay()).isTrue();
      if (i + 1 < alertTimes.size()) {
        assertThat(snap.nextAlertAt()).contains(alertTimes.get(i + 1));
      } else {
        assertThat(snap.nextAlertAt()).isEmpty();
      }
    }

    // No more alerts after the final one
    assertThat(session.jumpToNextAlert()).isEmpty();

    // Scrubbing backward to 2 hours allows jumping to alert #2 (3h45m) again
    ReplayScrubSnapshot rewound = session.scrubTo(T0.plus(Duration.ofHours(2)));
    assertThat(rewound.alertsUpToTime()).hasSize(2);
    assertThat(rewound.nextAlertAt()).contains(alertTimes.get(2));
    assertThat(session.jumpToNextAlert().orElseThrow().clockTime()).isEqualTo(alertTimes.get(2));
  }

  @Test
  @Tag("HT-RPL-01")
  @DisplayName("3.1.2 Done-when: scrubbing anywhere across a 6-hour recording (108,025 events) responds within 500 ms")
  void scrubbingAnywhereInSixHoursRespondsWithin500Ms() {
    // 6 hours = 21,600 s; 10 helicopters at 0.5 Hz (every 2 s) = 108,000 position events + 25 alerts
    int aircraftCount = 10;
    int totalSeconds = (int) SIX_HOURS.toSeconds();
    int alertCount = 25;
    int alertIntervalSeconds = totalSeconds / (alertCount + 1);

    List<RecordedSurveillanceEvent> events = new ArrayList<>(108_050);
    int nextAlertIdx = 1;
    for (int sec = 0; sec < totalSeconds; sec += 2) {
      Instant ts = T0.plusSeconds(sec);
      for (int a = 0; a < aircraftCount; a++) {
        String icao = String.format("4581%02d", a);
        events.add(
            new RecordedSurveillanceEvent(
                "p-" + sec + "-" + a,
                RecordedEventType.POSITION_REPORT,
                ts,
                icao,
                "{\"lat\":55.6,\"lon\":12.6,\"altFt\":1500}",
                "helitrack-simulator",
                OPEN));
      }
      if (nextAlertIdx <= alertCount && sec >= nextAlertIdx * alertIntervalSeconds) {
        events.add(
            new RecordedSurveillanceEvent(
                "a-" + nextAlertIdx,
                RecordedEventType.ALERT_EVENT,
                ts.plusMillis(500),
                "ALT-" + nextAlertIdx,
                "{\"type\":\"AIRSPACE_ENTRY\"}",
                "alert-engine",
                OPEN));
        nextAlertIdx++;
      }
    }

    assertThat(events).hasSize(108_025);

    ReplaySession session =
        new ReplaySession("rpl-6h-bench", T0, T0.plus(SIX_HOURS), events, OPEN, (dest, env) -> {});

    // Warm up JIT
    for (int w = 0; w < 10; w++) {
      session.scrubTo(T0.plusSeconds(w * 2_000L));
    }

    // 50 scrub targets: start boundary, end boundary, forward, backward, and seeded random across 6 hours
    List<Instant> targets = new ArrayList<>(50);
    targets.add(T0);
    targets.add(T0.plus(SIX_HOURS));
    targets.add(T0.plus(Duration.ofHours(3)));
    targets.add(T0.plusSeconds(10));
    targets.add(T0.plus(Duration.ofMinutes(359)));
    Random rng = new Random(20261229L);
    while (targets.size() < 50) {
      targets.add(T0.plusSeconds(rng.nextInt(totalSeconds + 1)));
    }

    double[] latenciesMs = new double[targets.size()];
    for (int i = 0; i < targets.size(); i++) {
      Instant target = targets.get(i);
      long startNs = System.nanoTime();
      ReplayScrubSnapshot snap = session.scrubTo(target);
      long elapsedNs = System.nanoTime() - startNs;
      latenciesMs[i] = elapsedNs / 1_000_000.0;

      assertThat(snap.clockTime()).isEqualTo(target);
      assertThat(snap.replay()).isTrue();
      // Every aircraft has a position at T0 (sec == 0), so all 10 are always reconstructed
      assertThat(snap.latestPositionBySubject()).hasSize(aircraftCount);
      for (RecordedSurveillanceEvent pos : snap.latestPositionBySubject().values()) {
        assertThat(pos.occurredAt()).isBeforeOrEqualTo(target);
      }
    }

    Arrays.sort(latenciesMs);
    double p50 = latenciesMs[(int) Math.floor(0.50 * (latenciesMs.length - 1))];
    double p95 = latenciesMs[(int) Math.floor(0.95 * (latenciesMs.length - 1))];
    double p99 = latenciesMs[(int) Math.floor(0.99 * (latenciesMs.length - 1))];
    double max = latenciesMs[latenciesMs.length - 1];

    System.out.printf(
        "[3.1.2 6-hour scrub benchmark: 108,025 events, 50 scrubs] p50=%.3f ms, p95=%.3f ms, p99=%.3f ms, max=%.3f ms%n",
        p50, p95, p99, max);

    assertThat(p95).isLessThanOrEqualTo(500.0);
    assertThat(p99).isLessThanOrEqualTo(500.0);
    assertThat(max).isLessThanOrEqualTo(500.0);
  }
}
