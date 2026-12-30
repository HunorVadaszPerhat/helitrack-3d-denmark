package dk.helitrack.application.replay;

import dk.helitrack.domain.replay.ReplayEnvelope;

/** Outbound publishing port for isolated replay sessions (Sub-Task 3.1.1). */
public interface ReplayPublisher {

  /** Publishes one {@link ReplayEnvelope} to an isolated replay destination. */
  void publish(String destination, ReplayEnvelope envelope);
}
