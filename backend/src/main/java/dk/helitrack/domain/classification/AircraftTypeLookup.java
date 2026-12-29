package dk.helitrack.domain.classification;

import dk.helitrack.domain.model.Icao24;
import java.util.Optional;

/**
 * Optional lookup port resolving a 24-bit ICAO airframe address to its known ICAO Doc 8643 aircraft
 * type designator (for example from a local registry or the {@code aircraft} database table).
 */
@FunctionalInterface
public interface AircraftTypeLookup {

  Optional<String> findIcaoTypeDesignator(Icao24 icao24);

  /** Default empty lookup used when no airframe-to-type registry is configured. */
  static AircraftTypeLookup empty() {
    return icao24 -> Optional.empty();
  }
}
