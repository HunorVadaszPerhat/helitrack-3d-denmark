package dk.helitrack.domain.airpicture;

import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.prediction.KalmanTrackState;
import java.util.Optional;
import java.util.Set;

/**
 * Read-only view of one aircraft in the air picture (Sub-Task 3.3.1).
 *
 * @param number system track number, 1 to 65,535 as in ASTERIX item I062/040
 * @param icao24 ICAO address, or empty while only sensors without addresses see the aircraft
 * @param sensors every sensor that saw the aircraft within the last minute ({@code HT-SUR-03})
 * @param estimate position estimate used for matching; its altitude is a pressure altitude in
 *     metres, and means nothing until a sensor has reported one
 */
public record SystemTrack(
    int number, Optional<Icao24> icao24, Set<SurveillanceSource> sensors, KalmanTrackState estimate) {

  public SystemTrack {
    sensors = Set.copyOf(sensors);
  }
}
