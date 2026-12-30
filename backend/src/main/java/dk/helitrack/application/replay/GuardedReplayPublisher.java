package dk.helitrack.application.replay;

import dk.helitrack.domain.replay.ReplayChannelGuard;
import dk.helitrack.domain.replay.ReplayEnvelope;
import java.util.Objects;

/**
 * Security-enforcing decorator around any {@link ReplayPublisher} guaranteeing that replay data
 * can NEVER reach a live STOMP topic or live Kafka topic (Sub-Task 3.1.1; Design Rule 6).
 */
public final class GuardedReplayPublisher implements ReplayPublisher {

  private final ReplayPublisher delegate;

  public GuardedReplayPublisher(ReplayPublisher delegate) {
    this.delegate = Objects.requireNonNull(delegate, "delegate must not be null");
  }

  @Override
  public void publish(String destination, ReplayEnvelope envelope) {
    ReplayChannelGuard.assertReplayOnlyDestination(destination);
    Objects.requireNonNull(envelope, "envelope must not be null");
    if (!destination.equals(envelope.destination())) {
      throw new dk.helitrack.domain.replay.ReplayIsolationViolationException(
          "Destination mismatch: target '"
              + destination
              + "' does not match envelope destination '"
              + envelope.destination()
              + "'");
    }
    delegate.publish(destination, envelope);
  }
}
