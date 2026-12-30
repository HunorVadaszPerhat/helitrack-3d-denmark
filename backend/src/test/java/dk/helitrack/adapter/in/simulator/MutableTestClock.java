package dk.helitrack.adapter.in.simulator;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

/** Settable UTC clock so tests can move simulated time without sleeping. */
final class MutableTestClock extends Clock {

  private final AtomicReference<Instant> current;

  MutableTestClock(Instant initial) {
    this.current = new AtomicReference<>(initial);
  }

  void advance(Duration duration) {
    current.updateAndGet(instant -> instant.plus(duration));
  }

  @Override
  public ZoneId getZone() {
    return ZoneOffset.UTC;
  }

  @Override
  public Clock withZone(ZoneId zone) {
    return this;
  }

  @Override
  public Instant instant() {
    return current.get();
  }
}
