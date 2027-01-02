package dk.helitrack.application.offshore;

import dk.helitrack.domain.offshore.SearchConditions;
import java.util.Optional;
import java.util.UUID;

/** Port to what a search needs after a restart (Sub-Task 3.5.4). */
public interface SearchLog {

  /** Replaces the position of this flight, unless a newer one is stored. */
  void saveSeen(UUID flightId, SeenPosition seen);

  Optional<SeenPosition> findSeen(UUID flightId);

  /**
   * Stores an entry for good.
   *
   * @return false if this entry of the flight exists already, so somebody else was faster
   */
  boolean append(UUID flightId, SearchConditions conditions);

  Optional<SearchConditions> findNewestConditions(UUID flightId);
}
