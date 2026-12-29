package dk.helitrack.domain.model;

/**
 * Direction of motion over the ground measured clockwise in degrees from <b>True North</b>,
 * strictly within the half-open interval {@code [0.0, 360.0)} (HT-DOM-01).
 *
 * <p>Track over ground is distinct from aircraft magnetic heading (wind drift separates the two,
 * especially in low-speed helicopter flight).
 */
public record TrueTrack(double degrees) {

  public static final double MIN_DEGREES = 0.0;
  public static final double MAX_EXCLUSIVE_DEGREES = 360.0;

  public TrueTrack {
    if (!Double.isFinite(degrees)) {
      throw new DomainValidationException(
          RejectionCause.INVALID_TRUE_TRACK, "TrueTrack degrees must be finite: " + degrees);
    }
    if (degrees < MIN_DEGREES || degrees >= MAX_EXCLUSIVE_DEGREES) {
      throw new DomainValidationException(
          RejectionCause.INVALID_TRUE_TRACK,
          String.format("TrueTrack out of range [0.0, 360.0): %.4f deg", degrees));
    }
    // Canonicalize -0.0 to +0.0 for deterministic equality and hashing.
    if (degrees == 0.0) {
      degrees = 0.0;
    }
  }

  public static TrueTrack ofDegrees(double degrees) {
    return new TrueTrack(degrees);
  }

  public double inDegrees() {
    return degrees;
  }

  public double inRadians() {
    return Math.toRadians(degrees);
  }

  /**
   * Returns the signed shortest angular difference from this track to {@code other} in {@code
   * (-180.0, +180.0]} degrees (positive clockwise / right turn, negative counter-clockwise / left
   * turn).
   */
  public double angularDifferenceDegrees(TrueTrack other) {
    if (other == null) {
      throw new DomainValidationException(
          RejectionCause.INVALID_TRUE_TRACK, "Target TrueTrack must not be null");
    }
    double diff = (other.degrees - this.degrees + 540.0) % 360.0 - 180.0;
    return diff == -180.0 ? 180.0 : diff;
  }
}
