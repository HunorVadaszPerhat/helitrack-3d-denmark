package dk.helitrack.domain.airspace;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-(aircraft, airspace) geofencing state machine with spatial hysteresis and minimum exit dwell
 * time (Sub-Task 2.5.4; {@code HT-AIR-01}).
 *
 * <p>Design guarantees:
 * <ul>
 *   <li><strong>Immediate entry ({@code HT-AIR-01}):</strong> the very first report inside an
 *       active volume transitions immediately to {@code INSIDE} and emits one {@link
 *       AirspaceAlertTransition#ENTERED} event (sub-millisecond, strictly {@code <= 2 s}).
 *   <li><strong>Anti-chatter exit hysteresis + dwell:</strong> once {@code INSIDE}, a track hugging
 *       the boundary that jitters briefly outside within {@link #exitHysteresisMetres} (default
 *       250 m) or for less than {@link #minExitDwell} (default 10 s) stays {@code INSIDE} with zero
 *       duplicate entry/exit alerts.
 *   <li><strong>Change-only events:</strong> steady-state reports inside or outside emit nothing.
 * </ul>
 */
public final class AirspaceAlertStateMachine {

  public static final double DEFAULT_EXIT_HYSTERESIS_METRES = 250.0;
  public static final Duration DEFAULT_MIN_EXIT_DWELL = Duration.ofSeconds(10);

  public enum TrackVolumeState {
    OUTSIDE,
    APPROACHING,
    INSIDE
  }

  private record Key(String icao24, String designator) {}

  private static final class EntryState {
    TrackVolumeState state = TrackVolumeState.OUTSIDE;
    Instant outsideBeyondHysteresisSince = null;
  }

  private final double exitHysteresisMetres;
  private final Duration minExitDwell;
  private final Clock clock;
  private final Map<Key, EntryState> states = new ConcurrentHashMap<>();

  public AirspaceAlertStateMachine() {
    this(DEFAULT_EXIT_HYSTERESIS_METRES, DEFAULT_MIN_EXIT_DWELL, Clock.systemUTC());
  }

  public AirspaceAlertStateMachine(
      double exitHysteresisMetres, Duration minExitDwell, Clock clock) {
    if (!Double.isFinite(exitHysteresisMetres) || exitHysteresisMetres < 0.0) {
      throw new IllegalArgumentException(
          "exitHysteresisMetres must be finite and >= 0: " + exitHysteresisMetres);
    }
    this.exitHysteresisMetres = exitHysteresisMetres;
    this.minExitDwell = Objects.requireNonNull(minExitDwell, "minExitDwell must not be null");
    if (minExitDwell.isNegative()) {
      throw new IllegalArgumentException("minExitDwell must not be negative");
    }
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  /** Returns the current state for {@code (icao24, designator)}. */
  public TrackVolumeState currentState(String icao24, String designator) {
    EntryState entry = states.get(new Key(icao24, designator));
    return entry == null ? TrackVolumeState.OUTSIDE : entry.state;
  }

  /**
   * Evaluates one spatial detection result for {@code icao24} at {@code reportTime} and returns an
   * {@link AirspaceAlertEvent} if and only if a state transition occurred.
   */
  public Optional<AirspaceAlertEvent> evaluate(
      String icao24, AirspaceDetectionResult detection, Instant reportTime) {
    Objects.requireNonNull(icao24, "icao24 must not be null");
    Objects.requireNonNull(detection, "detection must not be null");
    Objects.requireNonNull(reportTime, "reportTime must not be null");

    Key key = new Key(icao24, detection.volume().designator());
    EntryState entry = states.computeIfAbsent(key, ignored -> new EntryState());

    synchronized (entry) {
      // Inactive airspace never triggers entry or approaching alerts.
      if (!detection.active()) {
        if (entry.state == TrackVolumeState.INSIDE) {
          entry.state = TrackVolumeState.OUTSIDE;
          entry.outsideBeyondHysteresisSince = null;
          return Optional.of(
              buildEvent(
                  icao24,
                  detection,
                  AirspaceAlertTransition.EXITED,
                  reportTime,
                  "Airspace volume deactivated"));
        }
        if (entry.state == TrackVolumeState.APPROACHING) {
          entry.state = TrackVolumeState.OUTSIDE;
          return Optional.of(
              buildEvent(
                  icao24,
                  detection,
                  AirspaceAlertTransition.CLEARED,
                  reportTime,
                  "Airspace volume deactivated"));
        }
        return Optional.empty();
      }

      return switch (entry.state) {
        case OUTSIDE -> handleOutside(entry, icao24, detection, reportTime);
        case APPROACHING -> handleApproaching(entry, icao24, detection, reportTime);
        case INSIDE -> handleInside(entry, icao24, detection, reportTime);
      };
    }
  }

  private Optional<AirspaceAlertEvent> handleOutside(
      EntryState entry, String icao24, AirspaceDetectionResult detection, Instant reportTime) {
    if (detection.proximity() == AirspaceProximity.INSIDE) {
      entry.state = TrackVolumeState.INSIDE;
      entry.outsideBeyondHysteresisSince = null;
      return Optional.of(
          buildEvent(
              icao24,
              detection,
              AirspaceAlertTransition.ENTERED,
              reportTime,
              "Entered active " + detection.volume().type() + " " + detection.volume().designator()));
    }
    if (detection.proximity() == AirspaceProximity.APPROACHING) {
      entry.state = TrackVolumeState.APPROACHING;
      return Optional.of(
          buildEvent(
              icao24,
              detection,
              AirspaceAlertTransition.APPROACHING,
              reportTime,
              String.format(
                  "Approaching %s (%.0f m)",
                  detection.volume().designator(), detection.horizontalDistanceMetres())));
    }
    return Optional.empty();
  }

  private Optional<AirspaceAlertEvent> handleApproaching(
      EntryState entry, String icao24, AirspaceDetectionResult detection, Instant reportTime) {
    if (detection.proximity() == AirspaceProximity.INSIDE) {
      entry.state = TrackVolumeState.INSIDE;
      entry.outsideBeyondHysteresisSince = null;
      return Optional.of(
          buildEvent(
              icao24,
              detection,
              AirspaceAlertTransition.ENTERED,
              reportTime,
              "Entered active " + detection.volume().type() + " " + detection.volume().designator()));
    }
    if (detection.proximity() != AirspaceProximity.APPROACHING) {
      entry.state = TrackVolumeState.OUTSIDE;
      return Optional.of(
          buildEvent(
              icao24,
              detection,
              AirspaceAlertTransition.CLEARED,
              reportTime,
              "Cleared approach buffer for " + detection.volume().designator()));
    }
    return Optional.empty();
  }

  private Optional<AirspaceAlertEvent> handleInside(
      EntryState entry, String icao24, AirspaceDetectionResult detection, Instant reportTime) {
    // Still inside, or hovering inside the spatial hysteresis band -> reset exit dwell timer.
    boolean clearedHysteresis =
        detection.proximity() != AirspaceProximity.INSIDE
            && (detection.verticalRelation() != VerticalRelation.INSIDE
                || detection.horizontalDistanceMetres() >= exitHysteresisMetres);

    if (!clearedHysteresis) {
      entry.outsideBeyondHysteresisSince = null;
      return Optional.empty();
    }

    if (entry.outsideBeyondHysteresisSince == null) {
      entry.outsideBeyondHysteresisSince = reportTime;
    }

    Duration dwellOutside = Duration.between(entry.outsideBeyondHysteresisSince, reportTime);
    if (dwellOutside.compareTo(minExitDwell) >= 0) {
      entry.state =
          detection.proximity() == AirspaceProximity.APPROACHING
              ? TrackVolumeState.APPROACHING
              : TrackVolumeState.OUTSIDE;
      entry.outsideBeyondHysteresisSince = null;
      return Optional.of(
          buildEvent(
              icao24,
              detection,
              AirspaceAlertTransition.EXITED,
              reportTime,
              String.format(
                  "Exited %s (%.0f m outside for %d s)",
                  detection.volume().designator(),
                  detection.horizontalDistanceMetres(),
                  dwellOutside.toSeconds())));
    }
    return Optional.empty();
  }

  private AirspaceAlertEvent buildEvent(
      String icao24,
      AirspaceDetectionResult detection,
      AirspaceAlertTransition transition,
      Instant reportTime,
      String cause) {
    Instant detectedAt = clock.instant();
    long latencyMs = Math.max(0L, Duration.between(reportTime, detectedAt).toMillis());
    return new AirspaceAlertEvent(
        icao24,
        detection.volume().designator(),
        detection.volume().type(),
        transition,
        reportTime,
        detectedAt,
        latencyMs,
        detection.horizontalDistanceMetres(),
        cause);
  }
}
