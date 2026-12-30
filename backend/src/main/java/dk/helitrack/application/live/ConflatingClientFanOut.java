package dk.helitrack.application.live;

import dk.helitrack.application.live.LiveTrackMessages.LiveTrackDelta;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.stereotype.Service;

/**
 * Per-client conflating fan-out dispatcher enforcing backpressure and slow-client isolation
 * (Sub-Task 2.3.2, {@code HT-LIV-01}):
 *
 * <ul>
 *   <li><b>Newest value wins:</b> Each client holds a conflating {@code Map<trackKey, delta>}
 *       rather than an unbounded FIFO queue, bounding server memory strictly to {@code O(active
 *       aircraft)} even if a client stalls for hours.
 *   <li><b>1 Hz per aircraft &amp; client:</b> Delivers at most one update per {@code (clientId,
 *       trackKey)} per {@code minUpdateInterval} (default 1 s).
 *   <li><b>Zero head-of-line blocking:</b> Each client flushes asynchronously behind an {@code
 *       inFlight} guard; a stalled client is skipped immediately without delaying any healthy
 *       subscriber.
 * </ul>
 */
@Service
public class ConflatingClientFanOut {

  /** Default minimum interval between updates for the same aircraft to the same client (1 s). */
  public static final Duration DEFAULT_MIN_UPDATE_INTERVAL = Duration.ofSeconds(1);

  private final Duration minUpdateInterval;
  private final ConcurrentHashMap<String, ClientMailbox> mailboxes = new ConcurrentHashMap<>();

  public ConflatingClientFanOut() {
    this(DEFAULT_MIN_UPDATE_INTERVAL);
  }

  public ConflatingClientFanOut(Duration minUpdateInterval) {
    Objects.requireNonNull(minUpdateInterval, "minUpdateInterval must not be null");
    if (minUpdateInterval.isNegative()) {
      throw new IllegalArgumentException("minUpdateInterval must not be negative");
    }
    this.minUpdateInterval = minUpdateInterval;
  }

  /** Registers a subscriber for {@code regionId} with its own isolated delivery sink. */
  public void registerClient(String clientId, String regionId, ClientSink sink) {
    Objects.requireNonNull(clientId, "clientId must not be null");
    Objects.requireNonNull(regionId, "regionId must not be null");
    Objects.requireNonNull(sink, "sink must not be null");
    mailboxes.put(clientId, new ClientMailbox(clientId, regionId, sink));
  }

  /** Unregisters a client and immediately releases its mailbox memory. */
  public void unregisterClient(String clientId) {
    if (clientId != null) {
      mailboxes.remove(clientId);
    }
  }

  /**
   * Enqueues {@code delta} into every client subscribed to {@code delta.region()}, overwriting any
   * unsent older delta for the same {@code trackKey} ("newest value wins").
   */
  public void enqueue(LiveTrackDelta delta) {
    Objects.requireNonNull(delta, "delta must not be null");
    for (ClientMailbox mailbox : mailboxes.values()) {
      if (mailbox.regionId.equals(delta.region())) {
        mailbox.enqueue(delta);
      }
    }
  }

  /**
   * Dispatches due updates for every registered client using {@code executor} so a blocking/stalled
   * client never delays any healthy client.
   */
  public void flushAllAsync(Instant now, Executor executor) {
    Objects.requireNonNull(now, "now must not be null");
    Objects.requireNonNull(executor, "executor must not be null");
    for (ClientMailbox mailbox : mailboxes.values()) {
      if (!mailbox.hasPending()) {
        continue;
      }
      if (!mailbox.inFlight.compareAndSet(false, true)) {
        mailbox.skippedStalledFlushes.incrementAndGet();
        continue;
      }
      executor.execute(
          () -> {
            try {
              mailbox.flushDue(now, minUpdateInterval);
            } finally {
              mailbox.inFlight.set(false);
            }
          });
    }
  }

  /** Synchronous flush for a single client (useful for deterministic rate-limit checks). */
  public int flushClientSync(String clientId, Instant now) {
    ClientMailbox mailbox = mailboxes.get(clientId);
    if (mailbox == null) {
      return 0;
    }
    if (!mailbox.inFlight.compareAndSet(false, true)) {
      mailbox.skippedStalledFlushes.incrementAndGet();
      return 0;
    }
    try {
      return mailbox.flushDue(now, minUpdateInterval);
    } finally {
      mailbox.inFlight.set(false);
    }
  }

  public int pendingCount(String clientId) {
    ClientMailbox mailbox = mailboxes.get(clientId);
    return mailbox != null ? mailbox.pendingByTrackKey.size() : 0;
  }

  public long totalPendingAcrossAllClients() {
    long total = 0L;
    for (ClientMailbox mailbox : mailboxes.values()) {
      total += mailbox.pendingByTrackKey.size();
    }
    return total;
  }

  public ClientStats stats(String clientId) {
    ClientMailbox mailbox = mailboxes.get(clientId);
    if (mailbox == null) {
      return new ClientStats(0, 0L, 0L, 0L);
    }
    return new ClientStats(
        mailbox.pendingByTrackKey.size(),
        mailbox.deliveredCount.get(),
        mailbox.coalescedCount.get(),
        mailbox.skippedStalledFlushes.get());
  }

  /** Delivery target for one client session (e.g., STOMP session write). */
  @FunctionalInterface
  public interface ClientSink {
    void send(LiveTrackDelta delta);
  }

  public record ClientStats(
      int pendingTracks, long deliveredCount, long coalescedCount, long skippedStalledFlushes) {}

  private static final class ClientMailbox {
    final String clientId;
    final String regionId;
    final ClientSink sink;
    final ConcurrentHashMap<String, LiveTrackDelta> pendingByTrackKey = new ConcurrentHashMap<>();
    final ConcurrentHashMap<String, Instant> lastSentAtByTrackKey = new ConcurrentHashMap<>();
    final AtomicBoolean inFlight = new AtomicBoolean(false);
    final AtomicLong deliveredCount = new AtomicLong(0L);
    final AtomicLong coalescedCount = new AtomicLong(0L);
    final AtomicLong skippedStalledFlushes = new AtomicLong(0L);

    ClientMailbox(String clientId, String regionId, ClientSink sink) {
      this.clientId = clientId;
      this.regionId = regionId;
      this.sink = sink;
    }

    void enqueue(LiveTrackDelta delta) {
      LiveTrackDelta previous = pendingByTrackKey.put(delta.trackKey(), delta);
      if (previous != null) {
        coalescedCount.incrementAndGet();
      }
    }

    boolean hasPending() {
      return !pendingByTrackKey.isEmpty();
    }

    int flushDue(Instant now, Duration minInterval) {
      List<Map.Entry<String, LiveTrackDelta>> candidates =
          new ArrayList<>(pendingByTrackKey.entrySet());
      int sent = 0;

      for (Map.Entry<String, LiveTrackDelta> entry : candidates) {
        String trackKey = entry.getKey();
        Instant lastSent = lastSentAtByTrackKey.get(trackKey);
        if (lastSent != null && Duration.between(lastSent, now).compareTo(minInterval) < 0) {
          continue;
        }
        // Atomically claim the current newest delta; if an even newer one arrives concurrently,
        // it remains in pendingByTrackKey for the next window.
        LiveTrackDelta newest = pendingByTrackKey.get(trackKey);
        if (newest == null) {
          continue;
        }
        if (pendingByTrackKey.remove(trackKey, newest)) {
          sink.send(newest);
          lastSentAtByTrackKey.put(trackKey, now);
          deliveredCount.incrementAndGet();
          sent++;
        }
      }
      return sent;
    }
  }
}
