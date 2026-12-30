package dk.helitrack.application.airspace;

import dk.helitrack.domain.airspace.AirspaceVolume;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

/**
 * Outbound port for AIRAC-versioned airspace volume persistence (Sub-Task 2.5.2; {@code
 * HT-AIR-03}).
 *
 * <p>Implementations must preserve every historical cycle intact so queries for any past timestamp
 * return the exact airspace version that was valid then, while allowing future cycles to be
 * pre-loaded before their effective date.
 */
public interface AirspaceRepository {

  /**
   * Loads an AIRAC cycle's airspace volumes atomically, closing out prior open-ended versions on
   * the new cycle's {@code effectiveFrom} date without deleting or modifying historical geometry.
   *
   * @return number of volumes persisted for the cycle
   */
  int loadCycle(List<AirspaceVolume> volumes);

  /** Returns all airspace volumes valid on the given UTC calendar date ({@code HT-AIR-03}). */
  List<AirspaceVolume> findValidOn(LocalDate date);

  /** Returns all airspace volumes valid at the given UTC instant ({@code HT-AIR-03}). */
  default List<AirspaceVolume> findValidAt(Instant instant) {
    return findValidOn(instant.atZone(ZoneOffset.UTC).toLocalDate());
  }

  /** Lists all distinct AIRAC cycle identifiers stored in chronological order. */
  List<String> listLoadedCycles();
}
