package dk.helitrack.domain.airpicture;

import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.SurveillanceSource;
import java.util.Optional;
import java.util.Set;

/**
 * Read-only view of one aircraft in the air picture (Sub-Task 3.3.1).
 *
 * @param number system track number, 1 to 65,535 as in ASTERIX item I062/040
 * @param icao24 ICAO address, or empty while only sensors without addresses see the aircraft
 * @param sensors every sensor that saw the aircraft within the last minute ({@code HT-SUR-03})
 * @param estimate position and movement, fused from all these sensors (Sub-Task 3.3.2)
 * @param accuracyAssumed true if no sensor stated how accurate its positions are, so that the
 *     quality of the estimate rests on an assumption ({@code HT-RAP-02})
 */
public record SystemTrack(
    int number,
    Optional<Icao24> icao24,
    Set<SurveillanceSource> sensors,
    FusedEstimate estimate,
    boolean accuracyAssumed) {

  public SystemTrack {
    sensors = Set.copyOf(sensors);
  }
}
