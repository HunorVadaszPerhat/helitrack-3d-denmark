package dk.helitrack.application.live;

import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.application.live.ConflatingClientFanOut.ClientStats;
import dk.helitrack.application.live.LiveTrackMessages.DeltaType;
import dk.helitrack.application.live.LiveTrackMessages.LiveTrackDelta;
import dk.helitrack.application.live.LiveTrackMessages.LiveTrackItem;
import dk.helitrack.domain.release.ReleaseLabel;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Verifies Sub-Task 2.3.2 and requirement {@code HT-LIV-01}:
 *
 * <ul>
 *   <li>At most one update per aircraft, client, and second; the newest value always wins.
 *   <li>One client stalled for a simulated hour (3,600 s × 20 aircraft = 72,000 updates) delays no
 *       healthy client and keeps server mailbox memory strictly flat at {@code <= 20} entries.
 *   <li>With 500 concurrent tracks and a stalled subscriber, 95% of healthy client updates are
 *       delivered within 1 s of receipt ({@code HT-LIV-01}).
 * </ul>
 */
class ConflatingClientFanOutTest {

  private static final Logger log = LoggerFactory.getLogger(ConflatingClientFanOutTest.class);

  @Test
  @DisplayName("2.3.2: At most one update per aircraft, client, and second; newest value wins")
  void atMostOneUpdatePerAircraftPerSecondAndNewestWins() {
    ConflatingClientFanOut fanOut = new ConflatingClientFanOut(Duration.ofSeconds(1));
    List<LiveTrackDelta> received = new ArrayList<>();
    fanOut.registerClient("op-1", "north-sea", received::add);

    Instant t0 = Instant.parse("2026-12-30T15:00:00Z");

    // First update at t0 -> delivered immediately.
    fanOut.enqueue(delta("north-sea", 1L, "458801", 1000.0, t0));
    assertThat(fanOut.flushClientSync("op-1", t0)).isEqualTo(1);
    assertThat(received).hasSize(1);
    assertThat(received.getFirst().track().pressureAltitudeFeet()).isEqualTo(1000.0);

    // 9 rapid bursts within the same second (t0 + 100ms .. t0 + 900ms) -> none sent before t0 + 1s.
    for (int i = 2; i <= 10; i++) {
      Instant ts = t0.plusMillis(i * 90L);
      fanOut.enqueue(delta("north-sea", i, "458801", 1000.0 + i * 100.0, ts));
      assertThat(fanOut.flushClientSync("op-1", ts)).isZero();
    }
    assertThat(fanOut.pendingCount("op-1")).isEqualTo(1);

    // Once t0 + 1s arrives, exactly ONE update is sent — and it is the NEWEST (seq 10, 2000 ft).
    assertThat(fanOut.flushClientSync("op-1", t0.plusSeconds(1))).isEqualTo(1);
    assertThat(received).hasSize(2);
    assertThat(received.get(1).sequence()).isEqualTo(10L);
    assertThat(received.get(1).track().pressureAltitudeFeet()).isEqualTo(2000.0);

    ClientStats stats = fanOut.stats("op-1");
    assertThat(stats.deliveredCount()).isEqualTo(2L);
    assertThat(stats.coalescedCount()).isEqualTo(8L);
    assertThat(stats.pendingTracks()).isZero();
  }

  @Test
  @DisplayName(
      "2.3.2: One client stalled for a full hour delays nobody and server mailbox memory stays flat")
  void clientStalledForOneHourDelaysNobodyAndMemoryStaysFlat() throws Exception {
    ConflatingClientFanOut fanOut = new ConflatingClientFanOut(Duration.ofSeconds(1));
    int fleetSize = 20;
    int simulatedSeconds = 3_600; // 1 full hour -> 72,000 updates!

    CountDownLatch stalledEntered = new CountDownLatch(1);
    CountDownLatch releaseStalled = new CountDownLatch(1);
    List<LiveTrackDelta> stalledReceived = Collections.synchronizedList(new ArrayList<>());

    fanOut.registerClient(
        "client-stalled",
        "north-sea",
        delta -> {
          stalledEntered.countDown();
          try {
            releaseStalled.await(15, TimeUnit.SECONDS);
          } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
          }
          stalledReceived.add(delta);
        });

    // Until both flushes are over. A client that has the message, but whose flush still has to
    // return, would be skipped like a stalled one.
    CountDownLatch healthyInitialDone = new CountDownLatch(2);
    AtomicInteger healthy1Count = new AtomicInteger(0);
    AtomicInteger healthy2Count = new AtomicInteger(0);
    fanOut.registerClient(
        "client-healthy-1",
        "north-sea",
        d -> healthy1Count.incrementAndGet());
    fanOut.registerClient(
        "client-healthy-2",
        "north-sea",
        d -> healthy2Count.incrementAndGet());

    ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    Instant start = Instant.parse("2026-12-30T16:00:00Z");
    long seq = 0L;
    int maxObservedStalledPending = 0;

    try {
      // Trigger first flush so client-stalled enters its blocked socket write, and wait for healthy clients to complete their initial async flush.
      fanOut.enqueue(delta("north-sea", ++seq, "458800", 1000.0, start));
      fanOut.flushAllAsync(
          start,
          flush ->
              executor.execute(
                  () -> {
                    flush.run();
                    healthyInitialDone.countDown();
                  }));
      assertThat(stalledEntered.await(5, TimeUnit.SECONDS)).isTrue();
      assertThat(healthyInitialDone.await(5, TimeUnit.SECONDS)).isTrue();

      // Stream 1 full hour (3,600 s * 20 aircraft = 72,000 updates) while client-stalled is stuck.
      for (int sec = 1; sec <= simulatedSeconds; sec++) {
        Instant now = start.plusSeconds(sec);
        for (int a = 0; a < fleetSize; a++) {
          String icao = String.format("4588%02X", a);
          fanOut.enqueue(delta("north-sea", ++seq, icao, 1000.0 + sec, now));
        }
        // Healthy clients flush synchronously without waiting on client-stalled; stalled skips.
        fanOut.flushClientSync("client-healthy-1", now);
        fanOut.flushClientSync("client-healthy-2", now);
        fanOut.flushClientSync("client-stalled", now);

        int stalledPending = fanOut.pendingCount("client-stalled");
        if (stalledPending > maxObservedStalledPending) {
          maxObservedStalledPending = stalledPending;
        }
      }
    } finally {
      releaseStalled.countDown();
      executor.shutdown();
      executor.awaitTermination(5, TimeUnit.SECONDS);
    }

    ClientStats stalledStats = fanOut.stats("client-stalled");
    log.info(
        "2.3.2 1-hour stall test: healthy1={}, healthy2={}, stalledMaxPending={} (fleet={}), stalledCoalesced={}, stalledSkipped={}",
        healthy1Count.get(),
        healthy2Count.get(),
        maxObservedStalledPending,
        fleetSize,
        stalledStats.coalescedCount(),
        stalledStats.skippedStalledFlushes());

    // Healthy clients received every single one of the 72,000 hourly updates with zero delay.
    assertThat(healthy1Count.get()).isGreaterThanOrEqualTo(simulatedSeconds * fleetSize);
    assertThat(healthy2Count.get()).isGreaterThanOrEqualTo(simulatedSeconds * fleetSize);

    // Server memory for the stalled client NEVER exceeded the 20-aircraft fleet size!
    assertThat(maxObservedStalledPending)
        .as("Stalled client mailbox must stay bounded at <= active aircraft count")
        .isLessThanOrEqualTo(fleetSize);
    assertThat(stalledStats.coalescedCount()).isGreaterThan(70_000L);
    assertThat(stalledStats.skippedStalledFlushes()).isEqualTo(simulatedSeconds);
  }

  @Test
  @Tag("HT-LIV-01")
  @DisplayName("HT-LIV-01: 95% of 500-track position updates reach healthy clients within 1 s of receipt")
  void fiveHundredTracksDeliverWithinOneSecondP95EvenWithStalledClient() throws Exception {
    ConflatingClientFanOut fanOut = new ConflatingClientFanOut(Duration.ofSeconds(1));
    int trackCount = 500;
    int healthyClients = 5;

    CountDownLatch releaseStalled = new CountDownLatch(1);
    fanOut.registerClient(
        "stalled-op",
        "denmark",
        d -> {
          try {
            releaseStalled.await(10, TimeUnit.SECONDS);
          } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
          }
        });

    List<Long> latenciesMs = Collections.synchronizedList(new ArrayList<>(trackCount * healthyClients));
    CountDownLatch allHealthyDelivered = new CountDownLatch(trackCount * healthyClients);

    for (int c = 0; c < healthyClients; c++) {
      fanOut.registerClient(
          "healthy-op-" + c,
          "denmark",
          d -> {
            long lagMs = Duration.between(d.track().timeOfReceipt(), Instant.now()).toMillis();
            latenciesMs.add(Math.max(0L, lagMs));
            allHealthyDelivered.countDown();
          });
    }

    ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    try {
      Instant receiptNow = Instant.now();
      for (int i = 0; i < trackCount; i++) {
        String icao = String.format("458%03X", i);
        fanOut.enqueue(delta("denmark", i + 1L, icao, 1500.0 + (i % 500), receiptNow));
      }
      fanOut.flushAllAsync(receiptNow, executor);

      assertThat(allHealthyDelivered.await(5, TimeUnit.SECONDS))
          .as("All 500 tracks must be delivered to all 5 healthy clients")
          .isTrue();
    } finally {
      releaseStalled.countDown();
      executor.shutdown();
      executor.awaitTermination(5, TimeUnit.SECONDS);
    }

    long[] sorted = latenciesMs.stream().mapToLong(Long::longValue).sorted().toArray();
    long p95Ms = sorted[(int) Math.ceil(0.95 * sorted.length) - 1];
    long maxMs = sorted[sorted.length - 1];

    log.info(
        "HT-LIV-01 500-track fan-out ({} deliveries across {} healthy clients + 1 stalled): p95={} ms, max={} ms (budget <= 1000 ms)",
        sorted.length,
        healthyClients,
        p95Ms,
        maxMs);

    assertThat(sorted).hasSize(trackCount * healthyClients);
    assertThat(p95Ms)
        .as("HT-LIV-01 requires 95% of position updates within 1,000 ms of receipt with 500 tracks")
        .isLessThanOrEqualTo(1_000L);
  }

  private static LiveTrackDelta delta(
      String region, long seq, String icao24, double altFt, Instant receiptTime) {
    LiveTrackItem item =
        new LiveTrackItem(
            icao24 + ":sim-fanout",
            icao24,
            "sim-fanout",
            "SIMULATED",
            "SIM" + icao24.substring(3),
            55.55,
            8.10,
            altFt,
            altFt + 120.0,
            130.0,
            276.0,
            receiptTime.minusMillis(50),
            receiptTime, ReleaseLabel.OPEN);
    return new LiveTrackDelta(region, seq, DeltaType.UPSERT, item.trackKey(), item, receiptTime);
  }
}
