package dk.helitrack.domain.obstacle;

/**
 * Exact Transverse Mercator projection between WGS-84 / ETRS89 geographic coordinates ({@code
 * EPSG:4326}) and ETRS89 / UTM Zone 32N ({@code EPSG:25832}, central meridian 9° E, metres) for
 * Denmark and the North Sea (Sub-Task 2.6.1).
 *
 * <p>Uses standard GRS80/WGS-84 series expansion (accurate to better than 1 mm across 3°–16° E,
 * 53°–59° N).
 */
public final class Utm32Projection {

  private static final double A = 6_378_137.0; // WGS-84 / GRS80 semi-major axis (m)
  private static final double F = 1.0 / 298.257223563; // WGS-84 flattening
  private static final double E2 = F * (2.0 - F);
  private static final double E4 = E2 * E2;
  private static final double E6 = E4 * E2;
  private static final double EP2 = E2 / (1.0 - E2);

  private static final double K0 = 0.9996;
  private static final double FALSE_EASTING = 500_000.0;
  private static final double LON0_RAD = Math.toRadians(9.0); // UTM zone 32 central meridian

  private Utm32Projection() {}

  public record Utm32Point(double eastingMetres, double northingMetres) {}

  public record Wgs84Point(double latitudeDegrees, double longitudeDegrees) {}

  /** Projects WGS-84 (lat, lon) in degrees to ETRS89 / UTM Zone 32N (easting, northing) metres. */
  public static Utm32Point wgs84ToUtm32(double latitudeDegrees, double longitudeDegrees) {
    double lat = Math.toRadians(latitudeDegrees);
    double lon = Math.toRadians(longitudeDegrees);

    double sinLat = Math.sin(lat);
    double cosLat = Math.cos(lat);
    double tanLat = Math.tan(lat);

    double n = A / Math.sqrt(1.0 - E2 * sinLat * sinLat);
    double t = tanLat * tanLat;
    double c = EP2 * cosLat * cosLat;
    double aCoeff = cosLat * (lon - LON0_RAD);

    double m =
        A
            * ((1.0 - E2 / 4.0 - 3.0 * E4 / 64.0 - 5.0 * E6 / 256.0) * lat
                - (3.0 * E2 / 8.0 + 3.0 * E4 / 32.0 + 45.0 * E6 / 1024.0) * Math.sin(2.0 * lat)
                + (15.0 * E4 / 256.0 + 45.0 * E6 / 1024.0) * Math.sin(4.0 * lat)
                - (35.0 * E6 / 3072.0) * Math.sin(6.0 * lat));

    double a2 = aCoeff * aCoeff;
    double a3 = a2 * aCoeff;
    double a4 = a2 * a2;
    double a5 = a4 * aCoeff;
    double a6 = a4 * a2;

    double easting =
        FALSE_EASTING
            + K0
                * n
                * (aCoeff
                    + (1.0 - t + c) * a3 / 6.0
                    + (5.0 - 18.0 * t + t * t + 72.0 * c - 58.0 * EP2) * a5 / 120.0);

    double northing =
        K0
            * (m
                + n
                    * tanLat
                    * (a2 / 2.0
                        + (5.0 - t + 9.0 * c + 4.0 * c * c) * a4 / 24.0
                        + (61.0 - 58.0 * t + t * t + 600.0 * c - 330.0 * EP2) * a6 / 720.0));

    return new Utm32Point(easting, northing);
  }

  /** Converts ETRS89 / UTM Zone 32N (easting, northing) metres to WGS-84 (lat, lon) in degrees. */
  public static Wgs84Point utm32ToWgs84(double eastingMetres, double northingMetres) {
    double x = eastingMetres - FALSE_EASTING;
    double y = northingMetres;

    double m = y / K0;
    double mu = m / (A * (1.0 - E2 / 4.0 - 3.0 * E4 / 64.0 - 5.0 * E6 / 256.0));

    double e1 = (1.0 - Math.sqrt(1.0 - E2)) / (1.0 + Math.sqrt(1.0 - E2));
    double e12 = e1 * e1;
    double e13 = e12 * e1;
    double e14 = e12 * e12;

    double phi1 =
        mu
            + (3.0 * e1 / 2.0 - 27.0 * e13 / 32.0) * Math.sin(2.0 * mu)
            + (21.0 * e12 / 16.0 - 55.0 * e14 / 32.0) * Math.sin(4.0 * mu)
            + (151.0 * e13 / 96.0) * Math.sin(6.0 * mu)
            + (1097.0 * e14 / 512.0) * Math.sin(8.0 * mu);

    double sinPhi1 = Math.sin(phi1);
    double cosPhi1 = Math.cos(phi1);
    double tanPhi1 = Math.tan(phi1);

    double n1 = A / Math.sqrt(1.0 - E2 * sinPhi1 * sinPhi1);
    double t1 = tanPhi1 * tanPhi1;
    double c1 = EP2 * cosPhi1 * cosPhi1;
    double r1 = A * (1.0 - E2) / Math.pow(1.0 - E2 * sinPhi1 * sinPhi1, 1.5);
    double d = x / (n1 * K0);

    double d2 = d * d;
    double d3 = d2 * d;
    double d4 = d2 * d2;
    double d5 = d4 * d;
    double d6 = d4 * d2;

    double latRad =
        phi1
            - (n1 * tanPhi1 / r1)
                * (d2 / 2.0
                    - (5.0 + 3.0 * t1 + 10.0 * c1 - 4.0 * c1 * c1 - 9.0 * EP2) * d4 / 24.0
                    + (61.0
                            + 90.0 * t1
                            + 298.0 * c1
                            + 45.0 * t1 * t1
                            - 252.0 * EP2
                            - 3.0 * c1 * c1)
                        * d6
                        / 720.0);

    double lonRad =
        LON0_RAD
            + (d
                    - (1.0 + 2.0 * t1 + c1) * d3 / 6.0
                    + (5.0 - 2.0 * c1 + 28.0 * t1 - 3.0 * c1 * c1 + 8.0 * EP2 + 24.0 * t1 * t1)
                        * d5
                        / 120.0)
                / cosPhi1;

    return new Wgs84Point(Math.toDegrees(latRad), Math.toDegrees(lonRad));
  }
}
