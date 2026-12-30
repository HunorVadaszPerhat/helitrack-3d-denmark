package dk.helitrack.adapter.in.simulator;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Objects;

/**
 * Injectable UTC simulation clock supporting 1× to 60× time acceleration and fully deterministic
 * manual stepping (Sub-Task 1.4.4, HT-SIM-01).
 *
 * <p>Two modes share the same speed-multiplier contract ({@value #MIN_SPEED_MULTIPLIER}× to {@value
 * #MAX_SPEED_MULTIPLIER}×):
 *
 * <ul>
 *   <li><strong>Scaled wall-clock mode</strong> ({@link #scaled(Instant, double, Clock)}): advances
 *       simulated time at {@code speedMultiplier} times the elapsed duration of an injected wall
 *       {@link Clock}, never touching {@code System.currentTimeMillis()} directly.
 *   <li><strong>Manual deterministic mode</strong> ({@link #manual(Instant, double)}): completely
 *       decoupled from wall-clock jitter; callers advance time explicitly via {@link
 *       #advanceReal(Duration)} (scaled by {@code speedMultiplier}) or {@link
 *       #advanceSimulated(Duration)}.
 * </ul>
 *
 * <p>Expose as a standard {@link Clock} via {@link #asClock()} rather than subclassing {@link
 * Clock} directly, keeping Spring DI unambiguous alongside the application's system UTC clock.
 */
public final class SimulationClock {

  public static final double MIN_SPEED_MULTIPLIER = 1.0;
  public static final double MAX_SPEED_MULTIPLIER = 60.0;

  private final Instant initialStartTime;
  private final Clock wallClock; // null in manual mode
  private final Object lock = new Object();

  private Instant simAnchor;
  private Instant wallAnchor; // null in manual mode
  private double speedMultiplier;

  private SimulationClock(Instant startTime, double speedMultiplier, Clock wallClock) {
    Objects.requireNonNull(startTime, "startTime must not be null");
    validateSpeedMultiplier(speedMultiplier);
    this.initialStartTime = startTime;
    this.simAnchor = startTime;
    this.speedMultiplier = speedMultiplier;
    this.wallClock = wallClock;
    this.wallAnchor = wallClock != null ? wallClock.instant() : null;
  }

  /** Creates a scaled clock anchored at {@code startTime} driven by {@code wallClock}. */
  public static SimulationClock scaled(Instant startTime, double speedMultiplier, Clock wallClock) {
    Objects.requireNonNull(wallClock, "wallClock must not be null");
    return new SimulationClock(startTime, speedMultiplier, wallClock);
  }

  /** Creates a manual clock at 1× speed anchored at {@code startTime}. */
  public static SimulationClock manual(Instant startTime) {
    return new SimulationClock(startTime, MIN_SPEED_MULTIPLIER, null);
  }

  /** Creates a manual clock anchored at {@code startTime} with the given {@code speedMultiplier}. */
  public static SimulationClock manual(Instant startTime, double speedMultiplier) {
    return new SimulationClock(startTime, speedMultiplier, null);
  }

  /** Validates that {@code speedMultiplier} is finite and within [1.0, 60.0]. */
  public static void validateSpeedMultiplier(double speedMultiplier) {
    if (!Double.isFinite(speedMultiplier)
        || speedMultiplier < MIN_SPEED_MULTIPLIER
        || speedMultiplier > MAX_SPEED_MULTIPLIER) {
      throw new IllegalArgumentException(
          String.format(
              "speedMultiplier must be within [%.1f, %.1f], got: %s",
              MIN_SPEED_MULTIPLIER, MAX_SPEED_MULTIPLIER, speedMultiplier));
    }
  }

  /** Returns the current simulated UTC instant (monotonic; never moves backwards). */
  public Instant now() {
    synchronized (lock) {
      return computeCurrentLocked();
    }
  }

  /** Returns the initial simulated start instant configured when this clock was created. */
  public Instant startTime() {
    return initialStartTime;
  }

  /** Returns the active speed multiplier in [1.0, 60.0]. */
  public double speedMultiplier() {
    synchronized (lock) {
      return speedMultiplier;
    }
  }

  /**
   * Changes the speed multiplier without causing any discontinuity in simulated time by rebasing
   * the anchor at the current instant.
   */
  public void setSpeedMultiplier(double newSpeedMultiplier) {
    validateSpeedMultiplier(newSpeedMultiplier);
    synchronized (lock) {
      Instant currentSim = computeCurrentLocked();
      this.simAnchor = currentSim;
      if (wallClock != null) {
        this.wallAnchor = wallClock.instant();
      }
      this.speedMultiplier = newSpeedMultiplier;
    }
  }

  /**
   * Advances a manual clock by {@code realElapsed * speedMultiplier}.
   *
   * @throws IllegalStateException if this clock is in scaled wall-clock mode
   * @throws IllegalArgumentException if {@code realElapsed} is negative
   */
  public Instant advanceReal(Duration realElapsed) {
    Objects.requireNonNull(realElapsed, "realElapsed must not be null");
    if (realElapsed.isNegative()) {
      throw new IllegalArgumentException("realElapsed must not be negative: " + realElapsed);
    }
    synchronized (lock) {
      if (wallClock != null) {
        throw new IllegalStateException(
            "Cannot manually advance a scaled wall-clock SimulationClock; advance its wallClock instead");
      }
      long scaledNanos = scaleDurationNanos(realElapsed, speedMultiplier);
      simAnchor = simAnchor.plusNanos(scaledNanos);
      return simAnchor;
    }
  }

  /**
   * Advances a manual clock directly by {@code simulatedElapsed}, independent of speed multiplier.
   *
   * @throws IllegalStateException if this clock is in scaled wall-clock mode
   * @throws IllegalArgumentException if {@code simulatedElapsed} is negative
   */
  public Instant advanceSimulated(Duration simulatedElapsed) {
    Objects.requireNonNull(simulatedElapsed, "simulatedElapsed must not be null");
    if (simulatedElapsed.isNegative()) {
      throw new IllegalArgumentException(
          "simulatedElapsed must not be negative: " + simulatedElapsed);
    }
    synchronized (lock) {
      if (wallClock != null) {
        throw new IllegalStateException(
            "Cannot manually advance a scaled wall-clock SimulationClock; advance its wallClock instead");
      }
      simAnchor = simAnchor.plus(simulatedElapsed);
      return simAnchor;
    }
  }

  /** Returns a standard {@link Clock} view (UTC) backed by this {@link SimulationClock}. */
  public Clock asClock() {
    return new ClockView(this, ZoneOffset.UTC);
  }

  private Instant computeCurrentLocked() {
    if (wallClock == null) {
      return simAnchor;
    }
    Duration wallElapsed = Duration.between(wallAnchor, wallClock.instant());
    if (wallElapsed.isNegative() || wallElapsed.isZero()) {
      return simAnchor;
    }
    return simAnchor.plusNanos(scaleDurationNanos(wallElapsed, speedMultiplier));
  }

  private static long scaleDurationNanos(Duration duration, double multiplier) {
    double raw = duration.toNanos() * multiplier;
    return Math.round(raw);
  }

  private static final class ClockView extends Clock {

    private final SimulationClock delegate;
    private final ZoneId zone;

    private ClockView(SimulationClock delegate, ZoneId zone) {
      this.delegate = delegate;
      this.zone = zone;
    }

    @Override
    public ZoneId getZone() {
      return zone;
    }

    @Override
    public Clock withZone(ZoneId targetZone) {
      Objects.requireNonNull(targetZone, "zone must not be null");
      return targetZone.equals(zone) ? this : new ClockView(delegate, targetZone);
    }

    @Override
    public Instant instant() {
      return delegate.now();
    }
  }
}
