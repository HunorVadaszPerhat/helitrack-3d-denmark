package dk.helitrack.application.offshore;

import dk.helitrack.domain.offshore.OffshoreFlight;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Port to the permanent record of offshore flights (Sub-Task 3.5.1). Versions never change. */
public interface OffshoreFlightLog {

  /**
   * Stores one version.
   *
   * @return false if this version of the flight exists already, so somebody else was faster
   */
  boolean append(OffshoreFlight flight);

  /** Stores the start of an alerting phase, unless it is there already (Sub-Task 3.5.3). */
  void recordPhase(PhaseStart phase);

  /** Stores who has acknowledged it. The phase itself has to be stored before (Sub-Task 3.5.6). */
  void recordAcknowledged(PhaseAcknowledged acknowledged);

  Optional<OffshoreFlight> findNewest(UUID id);

  /** The newest version of every open flight, and of those that were closed after this time. */
  List<OffshoreFlight> findOpenOrClosedAfter(Instant time);
}
