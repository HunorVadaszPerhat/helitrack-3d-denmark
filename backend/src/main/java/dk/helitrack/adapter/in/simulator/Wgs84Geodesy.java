package dk.helitrack.adapter.in.simulator;

import dk.helitrack.domain.model.Wgs84Position;
import java.util.Objects;

/**
 * WGS-84 ellipsoid local tangent-plane geodesy helpers for fixed-step helicopter kinematics
 * (Sub-Task 1.4.1).
 *
 * <p>Uses the official WGS-84 semi-major axis ({@code a = 6,378,137.0 m}), flattening ({@code f =
 * 1 / 298.257223563}), and exact international nautical mile ({@code 1 NM = 1,852 m}).
 */
public final class Wgs84Geodesy {

  /** WGS-84 equatorial radius in metres. */
  public static final double SEMI_MAJOR_AXIS_METRES = 6_378_137.0;

  /** WGS-84 flattening factor. */
  public static final double FLATTENING = 1.0 / 298.257223563;

  /** WGS-84 first eccentricity squared: {@code e^2 = 2f - f^2}. */
  public static final double ECCENTRICITY_SQUARED = FLATTENING * (2.0 - FLATTENING);

  /** Exact ICAO Annex 5 international nautical mile in metres. */
  public static final double METRES_PER_NAUTICAL_MILE = 1_852.0;

  private Wgs84Geodesy() {}

  /**
   * Advances {@code origin} by local tangent-plane displacements {@code deltaNorthMetres} and {@code
   * deltaEastMetres} using WGS-84 meridional ({@code M}) and prime-vertical ({@code N}) radii of
   * curvature at the midpoint latitude.
   */
  public static Wgs84Position displace(
      Wgs84Position origin, double deltaNorthMetres, double deltaEastMetres) {
    Objects.requireNonNull(origin, "origin must not be null");
    if (deltaNorthMetres == 0.0 && deltaEastMetres == 0.0) {
      return origin;
    }

    double latRad = Math.toRadians(origin.latitudeDegrees());
    double mRadius = meridionalRadius(latRad);
    double deltaLatRad = deltaNorthMetres / mRadius;

    double midLatRad = latRad + 0.5 * deltaLatRad;
    double nRadius = primeVerticalRadius(midLatRad);
    double cosMidLat = Math.max(1e-9, Math.cos(midLatRad));
    double deltaLonRad = deltaEastMetres / (nRadius * cosMidLat);

    double nextLat = clampLatitude(origin.latitudeDegrees() + Math.toDegrees(deltaLatRad));
    double nextLon = wrapLongitude(origin.longitudeDegrees() + Math.toDegrees(deltaLonRad));
    return Wgs84Position.of(nextLat, nextLon);
  }

  /**
   * Computes ground distance in metres between two WGS-84 positions using local ellipsoidal radii
   * at the midpoint latitude (accurate to better than 10 ppm across Danish regional ranges).
   */
  public static double distanceMetres(Wgs84Position a, Wgs84Position b) {
    Objects.requireNonNull(a, "a must not be null");
    Objects.requireNonNull(b, "b must not be null");

    double lat1 = Math.toRadians(a.latitudeDegrees());
    double lat2 = Math.toRadians(b.latitudeDegrees());
    double midLat = 0.5 * (lat1 + lat2);

    double dLat = lat2 - lat1;
    double dLon = Math.toRadians(shortestLongitudeDelta(a.longitudeDegrees(), b.longitudeDegrees()));

    double north = dLat * meridionalRadius(midLat);
    double east = dLon * primeVerticalRadius(midLat) * Math.cos(midLat);
    return Math.hypot(north, east);
  }

  /** Computes ground distance in international nautical miles ({@code 1 NM = 1,852 m}). */
  public static double distanceNauticalMiles(Wgs84Position a, Wgs84Position b) {
    return distanceMetres(a, b) / METRES_PER_NAUTICAL_MILE;
  }

  /**
   * Computes true bearing in degrees {@code [0.0, 360.0)} from {@code from} toward {@code to} using
   * local WGS-84 ellipsoidal tangent displacements.
   */
  public static double bearingDegrees(Wgs84Position from, Wgs84Position to) {
    Objects.requireNonNull(from, "from must not be null");
    Objects.requireNonNull(to, "to must not be null");

    double lat1 = Math.toRadians(from.latitudeDegrees());
    double lat2 = Math.toRadians(to.latitudeDegrees());
    double midLat = 0.5 * (lat1 + lat2);

    double north = (lat2 - lat1) * meridionalRadius(midLat);
    double east =
        Math.toRadians(shortestLongitudeDelta(from.longitudeDegrees(), to.longitudeDegrees()))
            * primeVerticalRadius(midLat)
            * Math.cos(midLat);
    if (north == 0.0 && east == 0.0) {
      return 0.0;
    }
    return normalizeDegrees360(Math.toDegrees(Math.atan2(east, north)));
  }

  /** Normalizes any angle in degrees into the canonical half-open interval {@code [0.0, 360.0)}. */
  public static double normalizeDegrees360(double degrees) {
    double normalized = degrees % 360.0;
    if (normalized < 0.0) {
      normalized += 360.0;
    }
    return normalized == 0.0 || normalized >= 360.0 ? 0.0 : normalized;
  }

  /**
   * Returns the signed shortest turn angle from {@code fromDegrees} to {@code toDegrees} in {@code
   * (-180.0, +180.0]} (positive clockwise / right turn, negative counter-clockwise / left turn).
   */
  public static double shortestTurnDegrees(double fromDegrees, double toDegrees) {
    double diff = (normalizeDegrees360(toDegrees) - normalizeDegrees360(fromDegrees) + 540.0)
        % 360.0 - 180.0;
    return diff == -180.0 ? 180.0 : diff;
  }

  private static double meridionalRadius(double latRad) {
    double sinLat = Math.sin(latRad);
    double denom = 1.0 - ECCENTRICITY_SQUARED * sinLat * sinLat;
    return SEMI_MAJOR_AXIS_METRES * (1.0 - ECCENTRICITY_SQUARED) / Math.pow(denom, 1.5);
  }

  private static double primeVerticalRadius(double latRad) {
    double sinLat = Math.sin(latRad);
    double denom = 1.0 - ECCENTRICITY_SQUARED * sinLat * sinLat;
    return SEMI_MAJOR_AXIS_METRES / Math.sqrt(denom);
  }

  private static double clampLatitude(double lat) {
    return Math.max(Wgs84Position.MIN_LATITUDE, Math.min(Wgs84Position.MAX_LATITUDE, lat));
  }

  private static double wrapLongitude(double lon) {
    double wrapped = ((lon + 180.0) % 360.0 + 360.0) % 360.0 - 180.0;
    return wrapped == -180.0 && lon > 0.0 ? 180.0 : wrapped;
  }

  private static double shortestLongitudeDelta(double lonA, double lonB) {
    double delta = lonB - lonA;
    if (delta > 180.0) {
      delta -= 360.0;
    } else if (delta < -180.0) {
      delta += 360.0;
    }
    return delta;
  }
}
