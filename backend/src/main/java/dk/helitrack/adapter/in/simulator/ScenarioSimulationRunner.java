package dk.helitrack.adapter.in.simulator;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Deterministic waypoint-guided simulation runner that steps every helicopter in a {@link
 * ScenarioDefinition} through {@link HelicopterKinematicsEngine} (Sub-Task 1.4.2).
 *
 * <p>Applies aviation wind-correction-angle (crab) guidance between waypoints, respects staggered
 * departure delays, transitions smoothly into earth-fixed hover legs at hoist/helipad waypoints,
 * and supports continuous circuit looping (such as Roskilde training circuits).
 */
public final class ScenarioSimulationRunner {

  /** Horizontal capture radius around a waypoint before advancing or initiating hover. */
  public static final double WAYPOINT_CAPTURE_RADIUS_NM = 0.25;

  private final ScenarioDefinition scenario;
  private final HelicopterKinematicsEngine kinematicsEngine;
  private final Instant startTime;
  private final List<FlightRuntime> runtimes;

  private Instant currentTime;

  public ScenarioSimulationRunner(
      ScenarioDefinition scenario,
      HelicopterKinematicsEngine kinematicsEngine,
      Instant startTime) {
    this.scenario = Objects.requireNonNull(scenario, "scenario must not be null");
    this.kinematicsEngine =
        Objects.requireNonNull(kinematicsEngine, "kinematicsEngine must not be null");
    this.startTime = Objects.requireNonNull(startTime, "startTime must not be null");
    this.currentTime = startTime;

    this.runtimes = new ArrayList<>(scenario.flights().size());
    for (ScenarioFlightPlan plan : scenario.flights()) {
      HelicopterKinematicState initialState =
          HelicopterKinematicState.initial(
              startTime,
              plan.initialPosition(),
              plan.initialAltitudeFeet(),
              plan.initialHeadingDegrees(),
              plan.departureDelaySeconds() > 0 ? 0.0 : plan.initialAirspeedKnots(),
              plan.departureDelaySeconds() > 0 || plan.onGround());
      this.runtimes.add(new FlightRuntime(plan, initialState));
    }
  }

  /** Immutable snapshot of all flights at one simulation instant. */
  public record ScenarioStepSnapshot(
      String scenarioId, Instant time, List<SimulatedFlightSample> flights) {
    public ScenarioStepSnapshot {
      flights = List.copyOf(flights);
    }
  }

  /** One helicopter's current kinematic state and mission progress at a given tick. */
  public record SimulatedFlightSample(
      ScenarioFlightPlan flightPlan,
      HelicopterKinematicState state,
      boolean departed,
      String activeWaypointName,
      int completedLoops) {}

  /** Advances the entire scenario by one fixed {@code stepDuration}. */
  public ScenarioStepSnapshot step(Duration stepDuration) {
    Objects.requireNonNull(stepDuration, "stepDuration must not be null");
    double dtSeconds = stepDuration.toNanos() / 1_000_000_000.0;
    Instant nextTime = currentTime.plus(stepDuration);
    double elapsedSeconds = Duration.between(startTime, nextTime).toNanos() / 1_000_000_000.0;

    List<SimulatedFlightSample> samples = new ArrayList<>(runtimes.size());
    for (FlightRuntime rt : runtimes) {
      if (elapsedSeconds < rt.plan.departureDelaySeconds()) {
        // Hold parked at departure pad until scheduled departure delay elapses.
        rt.state =
            HelicopterKinematicState.initial(
                nextTime,
                rt.plan.initialPosition(),
                rt.plan.initialAltitudeFeet(),
                rt.plan.initialHeadingDegrees(),
                0.0,
                true);
        samples.add(
            new SimulatedFlightSample(
                rt.plan,
                rt.state,
                false,
                rt.currentWaypoint().name(),
                rt.completedLoops));
        continue;
      }

      if (!rt.departed) {
        rt.departed = true;
      }

      FlightCommand command = computeGuidanceCommand(rt, scenario.wind(), dtSeconds);
      rt.state =
          kinematicsEngine.step(
              rt.state, rt.plan.profile(), command, scenario.wind(), stepDuration);

      samples.add(
          new SimulatedFlightSample(
              rt.plan,
              rt.state,
              true,
              rt.currentWaypoint().name(),
              rt.completedLoops));
    }

    currentTime = nextTime;
    return new ScenarioStepSnapshot(scenario.scenarioId(), currentTime, samples);
  }

  /** Returns the current simulation UTC instant. */
  public Instant currentTime() {
    return currentTime;
  }

  private FlightCommand computeGuidanceCommand(
      FlightRuntime rt, WindVector wind, double dtSeconds) {
    ScenarioWaypoint wp = rt.currentWaypoint();

    if (rt.terminalHover) {
      return FlightCommand.hover(wp.altitudeFeet(), wind.fromDirectionTrueDeg());
    }

    if (rt.remainingHoverSeconds > 0.0) {
      rt.remainingHoverSeconds = Math.max(0.0, rt.remainingHoverSeconds - dtSeconds);
      if (rt.remainingHoverSeconds == 0.0) {
        advanceWaypoint(rt);
      }
      return FlightCommand.hover(wp.altitudeFeet(), wind.fromDirectionTrueDeg());
    }

    double distanceNm =
        Wgs84Geodesy.distanceNauticalMiles(rt.state.position(), wp.position());
    if (distanceNm <= WAYPOINT_CAPTURE_RADIUS_NM) {
      if (wp.hoverSeconds() > 0) {
        rt.remainingHoverSeconds = wp.hoverSeconds();
        return FlightCommand.hover(wp.altitudeFeet(), wind.fromDirectionTrueDeg());
      }
      advanceWaypoint(rt);
      if (rt.terminalHover) {
        return FlightCommand.hover(wp.altitudeFeet(), wind.fromDirectionTrueDeg());
      }
      wp = rt.currentWaypoint();
    }

    double bearingDeg = Wgs84Geodesy.bearingDegrees(rt.state.position(), wp.position());
    double targetTasKnots = Math.min(wp.airspeedKnots(), rt.plan.profile().maxAirspeedKnots());
    double headingWithCrab = applyWindCorrectionAngle(bearingDeg, targetTasKnots, wind);
    return FlightCommand.cruise(targetTasKnots, headingWithCrab, wp.altitudeFeet())
        .sinkingAtMost(wp.descentFeetPerMinute());
  }

  private static void advanceWaypoint(FlightRuntime rt) {
    int nextIndex = rt.waypointIndex + 1;
    if (nextIndex < rt.plan.waypoints().size()) {
      rt.waypointIndex = nextIndex;
    } else if (rt.plan.loopWaypoints()) {
      rt.waypointIndex = 0;
      rt.completedLoops++;
    } else {
      rt.terminalHover = true;
    }
  }

  /**
   * Applies the aviation wind-correction-angle (E6-B crab) formula so the helicopter's ground track
   * aligns with {@code desiredCourseDeg} despite crosswind.
   */
  static double applyWindCorrectionAngle(
      double desiredCourseDeg, double targetTasKnots, WindVector wind) {
    if (targetTasKnots <= 1.0 || wind.speedKnots() <= 0.0) {
      return desiredCourseDeg;
    }
    double windAngleRad = Math.toRadians(wind.fromDirectionTrueDeg() - desiredCourseDeg);
    double sinWca = (wind.speedKnots() * Math.sin(windAngleRad)) / targetTasKnots;
    sinWca = Math.max(-0.85, Math.min(0.85, sinWca));
    double wcaDeg = Math.toDegrees(Math.asin(sinWca));
    return Wgs84Geodesy.normalizeDegrees360(desiredCourseDeg + wcaDeg);
  }

  private static final class FlightRuntime {
    private final ScenarioFlightPlan plan;
    private HelicopterKinematicState state;
    private boolean departed;
    private int waypointIndex;
    private double remainingHoverSeconds;
    private int completedLoops;
    private boolean terminalHover;

    private FlightRuntime(ScenarioFlightPlan plan, HelicopterKinematicState initialState) {
      this.plan = plan;
      this.state = initialState;
    }

    private ScenarioWaypoint currentWaypoint() {
      return plan.waypoints().get(waypointIndex);
    }
  }
}
