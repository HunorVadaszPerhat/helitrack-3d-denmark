package dk.helitrack.domain.surveillance;

import java.util.Objects;

/**
 * Safety guard ensuring that a position report lacking verified integrity data ({@code NIC >= 1}
 * and {@code SIL >= 1}) is marked and cannot clear an active alert (Sub-Task 3.2.2).
 */
public final class AlertClearanceIntegrityGuard {

  public enum ClearanceOutcome {
    /** Aircraft is geometrically clear AND position integrity is verified -> alert may clear. */
    ALLOW_CLEAR,
    /** Aircraft appears geometrically clear, but integrity is missing/zero -> hold alert active. */
    BLOCKED_NO_INTEGRITY,
    /** Aircraft is not geometrically clear -> keep alert active. */
    KEEP_ACTIVE
  }

  public record ClearanceDecision(
      ClearanceOutcome outcome,
      boolean alertCleared,
      SurveillanceQuality.IntegrityStatus integrityStatus,
      String reason) {}

  private AlertClearanceIntegrityGuard() {}

  public static ClearanceDecision evaluate(
      boolean geometricallyClear, SurveillanceQuality quality) {
    Objects.requireNonNull(quality, "quality must not be null");
    if (!geometricallyClear) {
      return new ClearanceDecision(
          ClearanceOutcome.KEEP_ACTIVE,
          false,
          quality.integrityStatus(),
          "Track has not exited the alerting volume");
    }
    if (!quality.canClearAlert()) {
      return new ClearanceDecision(
          ClearanceOutcome.BLOCKED_NO_INTEGRITY,
          false,
          quality.integrityStatus(),
          "Position marked "
              + quality.integrityStatus()
              + " (no verified NIC/SIL integrity data) — cannot clear active alert");
    }
    return new ClearanceDecision(
        ClearanceOutcome.ALLOW_CLEAR,
        true,
        quality.integrityStatus(),
        "Verified integrity (NIC="
            + quality.nic().orElse(-1)
            + ", SIL="
            + quality.sil().orElse(-1)
            + ") confirms track is clear");
  }
}
