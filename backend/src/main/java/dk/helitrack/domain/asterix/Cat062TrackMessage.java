package dk.helitrack.domain.asterix;

/**
 * EUROCONTROL ASTERIX Category 062 Edition 1.21 System Track message for external displays
 * (Sub-Task 3.2.5).
 */
public record Cat062TrackMessage(
    int sac,
    int sic,
    double timeOfTrackSec,
    double latitudeDeg,
    double longitudeDeg,
    int trackNumber,
    int trackStatusPrimaryByte,
    Integer measuredFlightLevelFeet,
    Double vxMetresPerSec,
    Double vyMetresPerSec) {

  public Cat062TrackMessage {
    if (sac < 0 || sac > 255 || sic < 0 || sic > 255) {
      throw new IllegalArgumentException("SAC and SIC must be in 0..255");
    }
    if (timeOfTrackSec < 0 || timeOfTrackSec >= 86_400.0) {
      throw new IllegalArgumentException("timeOfTrackSec must be in [0, 86400)");
    }
    if (trackNumber < 0 || trackNumber > 0xFFFF) {
      throw new IllegalArgumentException("trackNumber must be in 0..65535");
    }
  }

  /** Convenience constructor for the core 5-item system track (I062/010, 070, 105, 040, 080). */
  public static Cat062TrackMessage core(
      int sac,
      int sic,
      double timeOfTrackSec,
      double latitudeDeg,
      double longitudeDeg,
      int trackNumber,
      int trackStatusPrimaryByte) {
    return new Cat062TrackMessage(
        sac,
        sic,
        timeOfTrackSec,
        latitudeDeg,
        longitudeDeg,
        trackNumber,
        trackStatusPrimaryByte,
        null,
        null,
        null);
  }
}
