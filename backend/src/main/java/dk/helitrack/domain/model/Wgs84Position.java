package dk.helitrack.domain.model;

/**
 * Validated WGS-84 geographic coordinates (EPSG:4326) in decimal degrees (HT-DOM-01).
 *
 * <p>Latitude is constrained to {@code [-90.0, +90.0]} degrees north and longitude to {@code
 * [-180.0, +180.0]} degrees east. Vertical height is intentionally excluded so callers must pair a
 * horizontal position with explicit unit- and datum-safe {@link Altitude} value objects.
 */
public record Wgs84Position(double latitudeDegrees, double longitudeDegrees) {

  public static final double MIN_LATITUDE = -90.0;
  public static final double MAX_LATITUDE = 90.0;
  public static final double MIN_LONGITUDE = -180.0;
  public static final double MAX_LONGITUDE = 180.0;

  public Wgs84Position {
    if (!Double.isFinite(latitudeDegrees)
        || latitudeDegrees < MIN_LATITUDE
        || latitudeDegrees > MAX_LATITUDE) {
      throw new DomainValidationException(
          RejectionCause.INVALID_POSITION,
          "WGS-84 latitude out of range [-90.0, 90.0]: " + latitudeDegrees);
    }
    if (!Double.isFinite(longitudeDegrees)
        || longitudeDegrees < MIN_LONGITUDE
        || longitudeDegrees > MAX_LONGITUDE) {
      throw new DomainValidationException(
          RejectionCause.INVALID_POSITION,
          "WGS-84 longitude out of range [-180.0, 180.0]: " + longitudeDegrees);
    }
    if (latitudeDegrees == 0.0) {
      latitudeDegrees = 0.0;
    }
    if (longitudeDegrees == 0.0) {
      longitudeDegrees = 0.0;
    }
  }

  public static Wgs84Position of(double latitudeDegrees, double longitudeDegrees) {
    return new Wgs84Position(latitudeDegrees, longitudeDegrees);
  }
}
