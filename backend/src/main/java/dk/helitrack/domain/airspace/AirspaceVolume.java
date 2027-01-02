package dk.helitrack.domain.airspace;

import dk.helitrack.domain.release.ReleaseLabel;
import java.util.Objects;

/**
 * Three-dimensional, scheduled, AIRAC-versioned airspace volume (Sub-Task 2.5.1; {@code HT-AIR-02},
 * {@code HT-AIR-03}).
 *
 * <p>Both {@link #lowerLimit()} and {@link #upperLimit()} carry mandatory {@link VerticalDatum}
 * instances so limits can never be evaluated in the wrong vertical reference.
 *
 * @param label who may see it (Sub-Task 3.6.3). Not the same as {@link AirspaceType#RESTRICTED},
 *     which is for pilots
 */
public record AirspaceVolume(
    String designator,
    String name,
    AirspaceType type,
    AirspaceClass airspaceClass,
    PolygonRing boundary,
    VerticalLimit lowerLimit,
    VerticalLimit upperLimit,
    ActivitySchedule activity,
    ValidityWindow validity,
    boolean synthetic,
    ReleaseLabel label) {

  public AirspaceVolume {
    if (designator == null || designator.isBlank()) {
      throw new IllegalArgumentException("designator must not be blank");
    }
    if (name == null || name.isBlank()) {
      throw new IllegalArgumentException("name must not be blank");
    }
    Objects.requireNonNull(type, "type must not be null");
    Objects.requireNonNull(airspaceClass, "airspaceClass must not be null");
    Objects.requireNonNull(boundary, "boundary must not be null");
    Objects.requireNonNull(lowerLimit, "lowerLimit must not be null");
    Objects.requireNonNull(upperLimit, "upperLimit must not be null");
    Objects.requireNonNull(activity, "activity must not be null");
    Objects.requireNonNull(validity, "validity must not be null");
    Objects.requireNonNull(label, "label must not be null");
    if (lowerLimit.datum() == VerticalDatum.UNL) {
      throw new IllegalArgumentException("Lower limit cannot have datum UNL");
    }
    if (lowerLimit.datum() == upperLimit.datum() && upperLimit.value() < lowerLimit.value()) {
      throw new IllegalArgumentException(
          "Upper limit ("
              + upperLimit.label()
              + ") must be >= lower limit ("
              + lowerLimit.label()
              + ")");
    }
  }
}
