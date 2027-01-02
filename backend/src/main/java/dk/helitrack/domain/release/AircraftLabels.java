package dk.helitrack.domain.release;

import dk.helitrack.domain.model.Icao24;
import java.util.Set;

/**
 * The rule that gives an aircraft its label (Sub-Task 3.6.3).
 *
 * <p>The label is not stored with the positions. It follows from the address whenever they are
 * read, so a new entry in the list protects old positions, too.
 */
public record AircraftLabels(Set<Icao24> restricted) {

  public AircraftLabels {
    restricted = Set.copyOf(restricted);
  }

  public ReleaseLabel of(Icao24 aircraft) {
    return restricted.contains(aircraft) ? ReleaseLabel.RESTRICTED : ReleaseLabel.OPEN;
  }
}
