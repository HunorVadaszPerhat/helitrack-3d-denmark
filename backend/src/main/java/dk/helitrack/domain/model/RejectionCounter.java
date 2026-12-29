package dk.helitrack.domain.model;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.LongAdder;

/**
 * Pure-Java, thread-safe counter that tracks rejected surveillance fields and reports grouped by
 * {@link RejectionCause} (HT-DOM-01).
 *
 * <p>Kept framework-free inside the domain so it can be unit-tested directly and bridged to
 * Micrometer metrics in the adapter layer.
 */
public final class RejectionCounter {

  private final EnumMap<RejectionCause, LongAdder> counts;

  public RejectionCounter() {
    this.counts = new EnumMap<>(RejectionCause.class);
    for (RejectionCause cause : RejectionCause.values()) {
      this.counts.put(cause, new LongAdder());
    }
  }

  public void record(RejectionCause cause) {
    Objects.requireNonNull(cause, "cause must not be null");
    counts.get(cause).increment();
  }

  public long count(RejectionCause cause) {
    Objects.requireNonNull(cause, "cause must not be null");
    return counts.get(cause).sum();
  }

  public long total() {
    long sum = 0L;
    for (LongAdder adder : counts.values()) {
      sum += adder.sum();
    }
    return sum;
  }

  /** Returns an immutable snapshot of all rejection counts by cause. */
  public Map<RejectionCause, Long> snapshot() {
    EnumMap<RejectionCause, Long> copy = new EnumMap<>(RejectionCause.class);
    for (Map.Entry<RejectionCause, LongAdder> entry : counts.entrySet()) {
      copy.put(entry.getKey(), entry.getValue().sum());
    }
    return Collections.unmodifiableMap(copy);
  }
}
