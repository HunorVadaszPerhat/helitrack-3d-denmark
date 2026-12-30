package dk.helitrack.domain.asterix;

import java.util.Objects;

/**
 * Named surveillance sensor entry in the ASTERIX SAC/SIC source table (Sub-Task 3.2.4; {@code
 * HT-SUR-03}).
 *
 * <p>For monoradar sources (Cat 048), {@code siteLatitudeDeg} and {@code siteLongitudeDeg} provide
 * the radar head's WGS-84 location required to convert polar {@code (RHO, THETA)} measurements into
 * WGS-84 coordinates.
 */
public record AsterixSensorSource(
    int sac,
    int sic,
    String sensorId,
    SensorKind sensorKind,
    double siteLatitudeDeg,
    double siteLongitudeDeg) {

  public enum SensorKind {
    ADSB_1090ES,
    MONORADAR_PSR_SSR,
    SYSTEM_TRACK_FUSION
  }

  public AsterixSensorSource {
    if (sac < 0 || sac > 255 || sic < 0 || sic > 255) {
      throw new IllegalArgumentException("SAC and SIC must be in 0..255");
    }
    if (sensorId == null || sensorId.isBlank()) {
      throw new IllegalArgumentException("sensorId must not be blank");
    }
    Objects.requireNonNull(sensorKind, "sensorKind must not be null");
  }

  public int sacSicKey() {
    return (sac << 8) | sic;
  }
}
