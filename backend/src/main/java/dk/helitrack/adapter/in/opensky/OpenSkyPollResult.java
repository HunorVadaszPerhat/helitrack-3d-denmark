package dk.helitrack.adapter.in.opensky;

import dk.helitrack.domain.model.RejectionCause;
import java.time.Instant;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;

/**
 * Typed result of a single OpenSky {@code /states/all} poll cycle (Sub-Task 1.3.2).
 *
 * <p>Carries validated domain observations, per-batch rejection counts by {@link RejectionCause}
 * (HT-DOM-01), emergency squawk detection within the poll cycle (HT-ING-03), and the provider's
 * remaining credit header for the credit-budget scheduler (1.3.3).
 */
public record OpenSkyPollResult(
    Instant snapshotTime,
    Instant receivedAt,
    List<OpenSkyStateObservation> observations,
    Map<RejectionCause, Long> batchRejections,
    OptionalInt rateLimitRemaining) {

  public OpenSkyPollResult {
    Objects.requireNonNull(snapshotTime, "snapshotTime must not be null");
    Objects.requireNonNull(receivedAt, "receivedAt must not be null");
    observations = List.copyOf(Objects.requireNonNull(observations, "observations must not be null"));
    Objects.requireNonNull(batchRejections, "batchRejections must not be null");
    EnumMap<RejectionCause, Long> copy = new EnumMap<>(RejectionCause.class);
    copy.putAll(batchRejections);
    batchRejections = Collections.unmodifiableMap(copy);
    rateLimitRemaining = rateLimitRemaining != null ? rateLimitRemaining : OptionalInt.empty();
  }

  public int acceptedCount() {
    return observations.size();
  }

  public long rejectedCount() {
    return batchRejections.values().stream().mapToLong(Long::longValue).sum();
  }

  /** Returns all observations in this poll cycle squawking 7500, 7600, or 7700 (HT-ING-03). */
  public List<OpenSkyStateObservation> emergencySquawkObservations() {
    return observations.stream().filter(OpenSkyStateObservation::hasEmergencySquawk).toList();
  }
}
