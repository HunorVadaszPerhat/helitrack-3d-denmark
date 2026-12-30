package dk.helitrack.domain.weather;

import java.util.Objects;

/**
 * Current regional weather snapshot binding an operational Danish airspace region to its freshest
 * station observation, computed age, staleness flag, and required DMI CC BY 4.0 attribution
 * (Sub-Task 2.4.1).
 */
public record RegionalWeatherSnapshot(
    String regionId,
    String regionName,
    WeatherObservation observation,
    long ageSeconds,
    boolean stale,
    String attribution) {

  public static final String DMI_ATTRIBUTION =
      "Data: Danish Meteorological Institute (DMI) Open Data — CC BY 4.0";

  public RegionalWeatherSnapshot {
    if (regionId == null || regionId.isBlank()) {
      throw new IllegalArgumentException("regionId must not be blank");
    }
    if (regionName == null || regionName.isBlank()) {
      throw new IllegalArgumentException("regionName must not be blank");
    }
    Objects.requireNonNull(observation, "observation must not be null");
    if (ageSeconds < 0) {
      throw new IllegalArgumentException("ageSeconds must be >= 0");
    }
    if (attribution == null || attribution.isBlank()) {
      throw new IllegalArgumentException("attribution must not be blank");
    }
  }
}
