package dk.helitrack.domain.classification;

import java.util.Locale;
import java.util.Objects;

/**
 * Reference entry from ICAO Doc 8643 mapping a 2–4 character ICAO aircraft type designator (for
 * example {@code AW39}, {@code S92}, {@code EC35}, {@code C172}) to its airframe class.
 */
public record AircraftTypeEntry(
    String icaoTypeDesignator, String modelName, AircraftClass aircraftClass) {

  public AircraftTypeEntry {
    if (icaoTypeDesignator == null || icaoTypeDesignator.isBlank()) {
      throw new IllegalArgumentException("icaoTypeDesignator must not be blank");
    }
    icaoTypeDesignator = icaoTypeDesignator.trim().toUpperCase(Locale.ROOT);
    modelName = (modelName == null || modelName.isBlank()) ? icaoTypeDesignator : modelName.trim();
    Objects.requireNonNull(aircraftClass, "aircraftClass must not be null");
    if (aircraftClass == AircraftClass.UNKNOWN) {
      throw new IllegalArgumentException(
          "Reference type table entries must specify HELICOPTER or NON_HELICOPTER: "
              + icaoTypeDesignator);
    }
  }
}
