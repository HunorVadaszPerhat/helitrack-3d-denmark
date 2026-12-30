package dk.helitrack.domain.replay;

import java.time.Instant;
import java.util.Objects;

/**
 * Single altitude and ground-speed sample for plotting altitude and speed over time in an
 * investigation workspace (Sub-Task 3.1.4).
 */
public record TelemetrySample(
    Instant timestamp,
    double altitudeFeet,
    double groundSpeedKnots) {

  public TelemetrySample {
    Objects.requireNonNull(timestamp, "timestamp must not be null");
    if (!Double.isFinite(altitudeFeet)) {
      throw new IllegalArgumentException("altitudeFeet must be finite");
    }
    if (!Double.isFinite(groundSpeedKnots) || groundSpeedKnots < 0) {
      throw new IllegalArgumentException("groundSpeedKnots must be finite and >= 0");
    }
  }
}
