package dk.helitrack.adapter.in.opensky;

/**
 * Origin of a state vector's position as encoded in OpenSky {@code /states/all} index 16
 * ({@code position_source}).
 */
public enum OpenSkyPositionSource {
  ADS_B(0),
  ASTERIX(1),
  MLAT(2),
  FLARM(3),
  UNKNOWN(-1);

  private final int code;

  OpenSkyPositionSource(int code) {
    this.code = code;
  }

  public int code() {
    return code;
  }

  public static OpenSkyPositionSource fromCode(Integer code) {
    if (code == null) {
      return UNKNOWN;
    }
    return switch (code) {
      case 0 -> ADS_B;
      case 1 -> ASTERIX;
      case 2 -> MLAT;
      case 3 -> FLARM;
      default -> UNKNOWN;
    };
  }
}
