package dk.helitrack.domain.surveillance;

import java.util.Optional;

/**
 * Compact Position Reporting (CPR) global and local airborne position decoder per ICAO Annex 10
 * Vol. IV / RTCA DO-260B (Sub-Task 3.2.1).
 */
public final class CprDecoder {

  private static final double NZ = 15.0;
  private static final double D_LAT_EVEN = 360.0 / (4.0 * NZ); // 6.0 deg
  private static final double D_LAT_ODD = 360.0 / (4.0 * NZ - 1.0); // 360/59 deg
  private static final double CPR_MAX = 131_072.0; // 2^17

  private CprDecoder() {}

  public record CprPosition(double latitudeDeg, double longitudeDeg) {}

  /**
   * Computes the number of longitude zones {@code NL(lat)} at the given latitude in degrees (1..59).
   */
  public static int nl(double latDeg) {
    double absLat = Math.abs(latDeg);
    if (absLat == 0.0) {
      return 59;
    }
    if (absLat >= 87.0) {
      return 1;
    }
    double oneMinusCos = 1.0 - Math.cos(Math.PI / (2.0 * NZ));
    double cosLat = Math.cos(Math.toRadians(absLat));
    double ratio = oneMinusCos / (cosLat * cosLat);
    if (ratio >= 2.0) {
      return 1;
    }
    return (int) Math.floor((2.0 * Math.PI) / Math.acos(1.0 - ratio));
  }

  /**
   * Globally decodes latitude and longitude from an even/odd CPR airborne position pair.
   *
   * @return decoded WGS-84 position, or {@link Optional#empty()} if the two frames straddle a
   *     longitude-zone transition ({@code NL(latEven) != NL(latOdd)}).
   */
  public static Optional<CprPosition> decodeGlobal(
      int latEvenCpr, int lonEvenCpr, int latOddCpr, int lonOddCpr, boolean mostRecentIsOdd) {
    double latCprEven = latEvenCpr / CPR_MAX;
    double lonCprEven = lonEvenCpr / CPR_MAX;
    double latCprOdd = latOddCpr / CPR_MAX;
    double lonCprOdd = lonOddCpr / CPR_MAX;

    double j = Math.floor(59.0 * latCprEven - 60.0 * latCprOdd + 0.5);
    double latEven = D_LAT_EVEN * (mod(j, 60.0) + latCprEven);
    double latOdd = D_LAT_ODD * (mod(j, 59.0) + latCprOdd);

    if (latEven >= 270.0) {
      latEven -= 360.0;
    }
    if (latOdd >= 270.0) {
      latOdd -= 360.0;
    }

    int nlEven = nl(latEven);
    int nlOdd = nl(latOdd);
    if (nlEven != nlOdd) {
      return Optional.empty();
    }

    double lat = mostRecentIsOdd ? latOdd : latEven;
    double lon;
    if (mostRecentIsOdd) {
      int ni = Math.max(nlOdd - 1, 1);
      double dLon = 360.0 / ni;
      double m = Math.floor(lonCprEven * (nlOdd - 1) - lonCprOdd * nlOdd + 0.5);
      lon = dLon * (mod(m, ni) + lonCprOdd);
    } else {
      int ni = Math.max(nlEven, 1);
      double dLon = 360.0 / ni;
      double m = Math.floor(lonCprEven * (nlEven - 1) - lonCprOdd * nlEven + 0.5);
      lon = dLon * (mod(m, ni) + lonCprEven);
    }

    if (lon >= 180.0) {
      lon -= 360.0;
    }
    return Optional.of(new CprPosition(lat, lon));
  }

  /**
   * Locally decodes an airborne position from a single even or odd CPR frame using a reference
   * position (receiver location or last known track position within ~180 NM).
   */
  public static CprPosition decodeLocal(
      int latCprRaw, int lonCprRaw, boolean isOdd, double refLatDeg, double refLonDeg) {
    double latCpr = latCprRaw / CPR_MAX;
    double lonCpr = lonCprRaw / CPR_MAX;

    double dLat = isOdd ? D_LAT_ODD : D_LAT_EVEN;
    double j = Math.floor(refLatDeg / dLat) + Math.floor(0.5 + mod(refLatDeg, dLat) / dLat - latCpr);
    double lat = dLat * (j + latCpr);

    int nlLat = nl(lat);
    int ni = Math.max(isOdd ? nlLat - 1 : nlLat, 1);
    double dLon = 360.0 / ni;
    double m = Math.floor(refLonDeg / dLon) + Math.floor(0.5 + mod(refLonDeg, dLon) / dLon - lonCpr);
    double lon = dLon * (m + lonCpr);

    if (lon >= 180.0) {
      lon -= 360.0;
    } else if (lon < -180.0) {
      lon += 360.0;
    }
    return new CprPosition(lat, lon);
  }

  private static double mod(double x, double y) {
    return x - y * Math.floor(x / y);
  }
}
