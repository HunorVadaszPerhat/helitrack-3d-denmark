package dk.helitrack.domain.asterix;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Lookup table mapping EUROCONTROL ASTERIX {@code (SAC, SIC)} source codes to named Danish
 * surveillance sensors ({@code HT-SUR-03}; Sub-Task 3.2.4).
 */
public final class AsterixSourceTable {

  private final Map<Integer, AsterixSensorSource> bySacSic = new HashMap<>();

  public AsterixSourceTable(Collection<AsterixSensorSource> sources) {
    if (sources != null) {
      for (AsterixSensorSource src : sources) {
        bySacSic.put(src.sacSicKey(), src);
      }
    }
  }

  public Optional<AsterixSensorSource> lookup(int sac, int sic) {
    return Optional.ofNullable(bySacSic.get(((sac & 0xFF) << 8) | (sic & 0xFF)));
  }

  /**
   * Resolves a human-readable sensor name for {@code (SAC, SIC)}, falling back to a deterministic
   * {@code UNKNOWN-SAC<sac>-SIC<sic>} label so no track ever lacks sensor attribution ({@code
   * HT-SUR-03}).
   */
  public String resolveSensorName(int sac, int sic) {
    return lookup(sac, sic)
        .map(AsterixSensorSource::sensorId)
        .orElseGet(() -> String.format("UNKNOWN-SAC%03d-SIC%03d", sac & 0xFF, sic & 0xFF));
  }
}
