package dk.helitrack.domain.replay;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Isolated virtual clock owned by a single {@link dk.helitrack.application.replay.ReplaySession},
 * completely independent of the live system clock (Sub-Task 3.1.1).
 */
public final class ReplayClock {

  public static final double MIN_PLAYBACK_SPEED = 0.5;
  public static final double MAX_PLAYBACK_SPEED = 60.0;

  private final Instant windowStart;
  private final Instant windowEnd;
  private Instant currentTime;
  private double playbackSpeed = 1.0;
  private boolean paused = true;

  public ReplayClock(Instant windowStart, Instant windowEnd) {
    this.windowStart = Objects.requireNonNull(windowStart, "windowStart must not be null");
    this.windowEnd = Objects.requireNonNull(windowEnd, "windowEnd must not be null");
    if (!windowEnd.isAfter(windowStart)) {
      throw new IllegalArgumentException("windowEnd must be strictly after windowStart");
    }
    this.currentTime = windowStart;
  }

  public Instant windowStart() {
    return windowStart;
  }

  public Instant windowEnd() {
    return windowEnd;
  }

  public Instant currentTime() {
    return currentTime;
  }

  public double playbackSpeed() {
    return playbackSpeed;
  }

  public boolean isPaused() {
    return paused;
  }

  /** Sets playback speed within the supported 0.5x to 60x range (Sub-Task 3.1.2). */
  public void setSpeed(double speed) {
    if (!Double.isFinite(speed) || speed < MIN_PLAYBACK_SPEED || speed > MAX_PLAYBACK_SPEED) {
      throw new IllegalArgumentException(
          "playbackSpeed must be in ["
              + MIN_PLAYBACK_SPEED
              + ", "
              + MAX_PLAYBACK_SPEED
              + "]: "
              + speed);
    }
    this.playbackSpeed = speed;
  }

  public void play(double speed) {
    setSpeed(speed);
    this.paused = false;
  }

  public void play() {
    this.paused = false;
  }

  public void pause() {
    this.paused = true;
  }

  /** Advances the virtual clock to {@code target}, clamped inside {@code [windowStart, windowEnd]}. */
  public Instant seekTo(Instant target) {
    Objects.requireNonNull(target, "target must not be null");
    if (target.isBefore(windowStart)) {
      this.currentTime = windowStart;
    } else if (target.isAfter(windowEnd)) {
      this.currentTime = windowEnd;
    } else {
      this.currentTime = target;
    }
    return this.currentTime;
  }

  /** Advances the virtual clock forward by {@code delta * playbackSpeed}. */
  public Instant stepBy(Duration wallDelta) {
    Objects.requireNonNull(wallDelta, "wallDelta must not be null");
    if (wallDelta.isNegative()) {
      throw new IllegalArgumentException("wallDelta must not be negative");
    }
    long scaledNanos = Math.round(wallDelta.toNanos() * playbackSpeed);
    return seekTo(currentTime.plusNanos(scaledNanos));
  }
}
