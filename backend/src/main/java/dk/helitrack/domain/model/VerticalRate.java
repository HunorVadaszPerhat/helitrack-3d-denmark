package dk.helitrack.domain.model;

/**
 * Validated climb rate (positive) or sink rate (negative) in metres per second (Sub-Task 3.4.3).
 *
 * <p>The limit is the largest value that an ADS-B velocity message can hold.
 */
public record VerticalRate(double metresPerSecond) {

  public static final double MAX_FEET_PER_MINUTE = 32_640;

  private static final double METRES_PER_SECOND_PER_FOOT_PER_MINUTE = 0.3048 / 60;

  public VerticalRate {
    // Written so that a value that is not a number fails as well.
    if (!(Math.abs(metresPerSecond)
        <= MAX_FEET_PER_MINUTE * METRES_PER_SECOND_PER_FOOT_PER_MINUTE)) {
      throw new DomainValidationException(
          RejectionCause.INVALID_VERTICAL_RATE,
          "VerticalRate out of range: " + metresPerSecond + " m/s");
    }
  }

  public static VerticalRate ofMetresPerSecond(double metresPerSecond) {
    return new VerticalRate(metresPerSecond);
  }

  public static VerticalRate ofFeetPerMinute(double feetPerMinute) {
    return new VerticalRate(feetPerMinute * METRES_PER_SECOND_PER_FOOT_PER_MINUTE);
  }

  public double inFeetPerMinute() {
    return metresPerSecond / METRES_PER_SECOND_PER_FOOT_PER_MINUTE;
  }
}
