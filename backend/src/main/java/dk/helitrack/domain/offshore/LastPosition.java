package dk.helitrack.domain.offshore;

import dk.helitrack.domain.model.Wgs84Position;
import java.time.Instant;
import java.util.Objects;

/**
 * Where a missing aircraft was last known to be (Sub-Task 3.5.4).
 *
 * @param place name of the place for {@link Source#REPORT}, else null
 * @param groundSpeedKnots for {@link Source#TRACK}, null if unknown
 * @param errorNm how far off it may be, the way down to the water included
 */
public record LastPosition(
    Source source,
    Wgs84Position position,
    Instant at,
    String place,
    Double groundSpeedKnots,
    double errorNm) {

  public enum Source {
    /** The air picture has seen it. */
    TRACK,
    /** The crew has reported this place. */
    REPORT,
    /** An operator has entered it, for example the position of a distress beacon. */
    ENTERED
  }

  public LastPosition {
    Objects.requireNonNull(source, "source must not be null");
    Objects.requireNonNull(position, "position must not be null");
    Objects.requireNonNull(at, "at must not be null");
    if (!(errorNm >= 0)) {
      throw new IllegalArgumentException("The position error must not be negative");
    }
  }
}
