package dk.helitrack.domain.obstacle;

import java.util.Objects;

/**
 * Aircraft-specific obstacle clearance view combining raw physical 3D clearance with hoist-exception
 * muting status (Sub-Task 2.6.4; {@code HT-OBS-01}, {@code HT-OBS-03}).
 *
 * <p>Physical clearance distances remain unmodified for situational awareness; {@code alertActive}
 * is suppressed only when a valid {@link HoistException} covers this exact aircraft and turbine at
 * the evaluation instant.
 */
public record AircraftObstacleClearance(
    String icao24,
    ObstacleClearanceResult clearance,
    boolean alertActive,
    boolean mutedByHoistException,
    String hoistExceptionId) {

  public AircraftObstacleClearance {
    if (icao24 == null || icao24.isBlank()) {
      throw new IllegalArgumentException("icao24 must not be blank");
    }
    Objects.requireNonNull(clearance, "clearance must not be null");
    if (mutedByHoistException && (hoistExceptionId == null || hoistExceptionId.isBlank())) {
      throw new IllegalArgumentException(
          "hoistExceptionId must be provided when mutedByHoistException is true");
    }
    if (mutedByHoistException && alertActive) {
      throw new IllegalArgumentException(
          "alertActive must be false when mutedByHoistException is true");
    }
  }

  /** As it would be if nobody had approved an exception (Sub-Task 3.6.3). */
  public AircraftObstacleClearance withoutException() {
    return new AircraftObstacleClearance(icao24, clearance, clearance.breached(), false, null);
  }
}
