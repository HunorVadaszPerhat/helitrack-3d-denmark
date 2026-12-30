package dk.helitrack.domain.prediction;

/**
 * High-precision WGS-84 ellipsoidal geodesy (Vincenty direct and inverse formulas) for dead
 * reckoning and track prediction over Denmark and the North Sea (Sub-Task 2.7.1).
 *
 * <p>Uses exact WGS-84 ellipsoid parameters ({@code a = 6,378,137.0 m}, {@code f =
 * 1/298.257223563}), achieving sub-millimetre accuracy without flat-Earth distortion at 55°–58° N.
 */
public final class Wgs84Ellipsoid {

  /** WGS-84 semi-major axis in metres. */
  public static final double SEMI_MAJOR_AXIS_M = 6_378_137.0;

  /** WGS-84 flattening. */
  public static final double FLATTENING = 1.0 / 298.257223563;

  /** WGS-84 semi-minor axis in metres. */
  public static final double SEMI_MINOR_AXIS_M = SEMI_MAJOR_AXIS_M * (1.0 - FLATTENING);

  private static final int MAX_ITERATIONS = 100;
  private static final double CONVERGENCE_TOLERANCE = 1e-12;

  private Wgs84Ellipsoid() {}

  public record DirectResult(
      double latitudeDegrees, double longitudeDegrees, double finalBearingDegrees) {}

  /**
   * Vincenty direct formula: given a start point ({@code latDeg}, {@code lonDeg}), an initial
   * forward azimuth ({@code bearingDeg}, clockwise from true North), and geodesic distance ({@code
   * distanceMetres} >= 0), computes the destination point and final bearing on the WGS-84
   * ellipsoid.
   */
  public static DirectResult direct(
      double latDeg, double lonDeg, double bearingDeg, double distanceMetres) {
    if (!Double.isFinite(latDeg)
        || !Double.isFinite(lonDeg)
        || !Double.isFinite(bearingDeg)
        || !Double.isFinite(distanceMetres)
        || distanceMetres < 0.0) {
      throw new IllegalArgumentException("Invalid arguments for WGS-84 direct geodesic");
    }
    double normalizedBearing = normalizeBearing(bearingDeg);
    if (distanceMetres < 1e-9) {
      return new DirectResult(latDeg, lonDeg, normalizedBearing);
    }

    double phi1 = Math.toRadians(latDeg);
    double lambda1 = Math.toRadians(lonDeg);
    double alpha1 = Math.toRadians(normalizedBearing);

    double sinAlpha1 = Math.sin(alpha1);
    double cosAlpha1 = Math.cos(alpha1);

    double tanU1 = (1.0 - FLATTENING) * Math.tan(phi1);
    double cosU1 = 1.0 / Math.sqrt(1.0 + tanU1 * tanU1);
    double sinU1 = tanU1 * cosU1;

    double sigma1 = Math.atan2(tanU1, cosAlpha1);
    double sinAlpha = cosU1 * sinAlpha1;
    double cosSqAlpha = 1.0 - sinAlpha * sinAlpha;
    double uSq =
        cosSqAlpha
            * (SEMI_MAJOR_AXIS_M * SEMI_MAJOR_AXIS_M - SEMI_MINOR_AXIS_M * SEMI_MINOR_AXIS_M)
            / (SEMI_MINOR_AXIS_M * SEMI_MINOR_AXIS_M);

    double bigA = 1.0 + uSq / 16384.0 * (4096.0 + uSq * (-768.0 + uSq * (320.0 - 175.0 * uSq)));
    double bigB = uSq / 1024.0 * (256.0 + uSq * (-128.0 + uSq * (74.0 - 47.0 * uSq)));

    double sigma = distanceMetres / (SEMI_MINOR_AXIS_M * bigA);
    double cos2SigmaM = 0.0;
    double sinSigma = 0.0;
    double cosSigma = 0.0;

    for (int i = 0; i < MAX_ITERATIONS; i++) {
      cos2SigmaM = Math.cos(2.0 * sigma1 + sigma);
      sinSigma = Math.sin(sigma);
      cosSigma = Math.cos(sigma);
      double deltaSigma =
          bigB
              * sinSigma
              * (cos2SigmaM
                  + bigB
                      / 4.0
                      * (cosSigma * (-1.0 + 2.0 * cos2SigmaM * cos2SigmaM)
                          - bigB
                              / 6.0
                              * cos2SigmaM
                              * (-3.0 + 4.0 * sinSigma * sinSigma)
                              * (-3.0 + 4.0 * cos2SigmaM * cos2SigmaM)));
      double prevSigma = sigma;
      sigma = distanceMetres / (SEMI_MINOR_AXIS_M * bigA) + deltaSigma;
      if (Math.abs(sigma - prevSigma) <= CONVERGENCE_TOLERANCE) {
        break;
      }
    }

    double tmp = sinU1 * sinSigma - cosU1 * cosSigma * cosAlpha1;
    double phi2 =
        Math.atan2(
            sinU1 * cosSigma + cosU1 * sinSigma * cosAlpha1,
            (1.0 - FLATTENING) * Math.sqrt(sinAlpha * sinAlpha + tmp * tmp));
    double lambda =
        Math.atan2(sinSigma * sinAlpha1, cosU1 * cosSigma - sinU1 * sinSigma * cosAlpha1);
    double c = FLATTENING / 16.0 * cosSqAlpha * (4.0 + FLATTENING * (4.0 - 3.0 * cosSqAlpha));
    double bigL =
        lambda
            - (1.0 - c)
                * FLATTENING
                * sinAlpha
                * (sigma
                    + c
                        * sinSigma
                        * (cos2SigmaM + c * cosSigma * (-1.0 + 2.0 * cos2SigmaM * cos2SigmaM)));
    double lambda2 = lambda1 + bigL;
    double alpha2 = Math.atan2(sinAlpha, -tmp);

    return new DirectResult(
        Math.toDegrees(phi2),
        normalizeLongitude(Math.toDegrees(lambda2)),
        normalizeBearing(Math.toDegrees(alpha2)));
  }

  /**
   * Vincenty inverse formula: computes the geodesic surface distance in metres between two WGS-84
   * positions.
   */
  public static double distanceMetres(double lat1Deg, double lon1Deg, double lat2Deg, double lon2Deg) {
    if (Math.abs(lat1Deg - lat2Deg) < 1e-12 && Math.abs(lon1Deg - lon2Deg) < 1e-12) {
      return 0.0;
    }

    double phi1 = Math.toRadians(lat1Deg);
    double phi2 = Math.toRadians(lat2Deg);
    double bigL = Math.toRadians(lon2Deg - lon1Deg);

    double u1 = Math.atan((1.0 - FLATTENING) * Math.tan(phi1));
    double u2 = Math.atan((1.0 - FLATTENING) * Math.tan(phi2));
    double sinU1 = Math.sin(u1);
    double cosU1 = Math.cos(u1);
    double sinU2 = Math.sin(u2);
    double cosU2 = Math.cos(u2);

    double lambda = bigL;
    double sinSigma = 0.0;
    double cosSigma = 0.0;
    double sigma = 0.0;
    double cosSqAlpha = 0.0;
    double cos2SigmaM = 0.0;

    for (int i = 0; i < MAX_ITERATIONS; i++) {
      double sinLambda = Math.sin(lambda);
      double cosLambda = Math.cos(lambda);
      double t1 = cosU2 * sinLambda;
      double t2 = cosU1 * sinU2 - sinU1 * cosU2 * cosLambda;
      sinSigma = Math.sqrt(t1 * t1 + t2 * t2);
      if (sinSigma == 0.0) {
        return 0.0;
      }
      cosSigma = sinU1 * sinU2 + cosU1 * cosU2 * cosLambda;
      sigma = Math.atan2(sinSigma, cosSigma);
      double sinAlpha = cosU1 * cosU2 * sinLambda / sinSigma;
      cosSqAlpha = 1.0 - sinAlpha * sinAlpha;
      cos2SigmaM = cosSqAlpha == 0.0 ? 0.0 : cosSigma - 2.0 * sinU1 * sinU2 / cosSqAlpha;
      double c = FLATTENING / 16.0 * cosSqAlpha * (4.0 + FLATTENING * (4.0 - 3.0 * cosSqAlpha));
      double prevLambda = lambda;
      lambda =
          bigL
              + (1.0 - c)
                  * FLATTENING
                  * sinAlpha
                  * (sigma
                      + c
                          * sinSigma
                          * (cos2SigmaM + c * cosSigma * (-1.0 + 2.0 * cos2SigmaM * cos2SigmaM)));
      if (Math.abs(lambda - prevLambda) <= CONVERGENCE_TOLERANCE) {
        break;
      }
    }

    double uSq =
        cosSqAlpha
            * (SEMI_MAJOR_AXIS_M * SEMI_MAJOR_AXIS_M - SEMI_MINOR_AXIS_M * SEMI_MINOR_AXIS_M)
            / (SEMI_MINOR_AXIS_M * SEMI_MINOR_AXIS_M);
    double bigA = 1.0 + uSq / 16384.0 * (4096.0 + uSq * (-768.0 + uSq * (320.0 - 175.0 * uSq)));
    double bigB = uSq / 1024.0 * (256.0 + uSq * (-128.0 + uSq * (74.0 - 47.0 * uSq)));
    double deltaSigma =
        bigB
            * sinSigma
            * (cos2SigmaM
                + bigB
                    / 4.0
                    * (cosSigma * (-1.0 + 2.0 * cos2SigmaM * cos2SigmaM)
                        - bigB
                            / 6.0
                            * cos2SigmaM
                            * (-3.0 + 4.0 * sinSigma * sinSigma)
                            * (-3.0 + 4.0 * cos2SigmaM * cos2SigmaM)));

    return SEMI_MINOR_AXIS_M * bigA * (sigma - deltaSigma);
  }

  /** Normalizes any bearing in degrees into {@code [0, 360)}. */
  public static double normalizeBearing(double degrees) {
    double mod = degrees % 360.0;
    return mod < 0.0 ? mod + 360.0 : mod;
  }

  private static double normalizeLongitude(double lonDeg) {
    double wrapped = ((lonDeg + 180.0) % 360.0 + 360.0) % 360.0 - 180.0;
    return wrapped == -180.0 ? 180.0 : wrapped;
  }
}
