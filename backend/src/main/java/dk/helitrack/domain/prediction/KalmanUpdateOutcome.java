package dk.helitrack.domain.prediction;

import java.util.Objects;

/**
 * Result of applying one {@link PositionMeasurement} to a {@link KalmanTrackFilter}, including
 * innovation gating diagnostics (Sub-Task 2.7.2).
 */
public record KalmanUpdateOutcome(
    KalmanTrackState state,
    boolean accepted,
    double mahalanobisDistanceSquared,
    double innovationMetres,
    String gateReason) {

  public KalmanUpdateOutcome {
    Objects.requireNonNull(state, "state must not be null");
    if (!Double.isFinite(mahalanobisDistanceSquared) || mahalanobisDistanceSquared < 0.0) {
      throw new IllegalArgumentException("mahalanobisDistanceSquared must be finite and >= 0");
    }
    if (!Double.isFinite(innovationMetres) || innovationMetres < 0.0) {
      throw new IllegalArgumentException("innovationMetres must be finite and >= 0");
    }
  }
}
