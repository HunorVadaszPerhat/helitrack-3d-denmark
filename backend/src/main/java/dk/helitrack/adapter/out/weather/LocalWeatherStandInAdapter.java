package dk.helitrack.adapter.out.weather;

import dk.helitrack.application.weather.WeatherCatalogService;
import dk.helitrack.application.weather.WeatherObservationPort;
import dk.helitrack.domain.weather.WeatherObservation;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Offline local stand-in for DMI Open Data (Sub-Task 2.4.1, Design Rule 5).
 *
 * <p>Supplies deterministic Danish synoptic weather observations for all four operational regions
 * when running without internet access, while preserving the exact DMI station IDs, parameters, and
 * CC BY 4.0 attribution structure.
 */
public class LocalWeatherStandInAdapter implements WeatherObservationPort {

  private static final String SOURCE_NAME = "Local Stand-In (DMI Open Data CC BY 4.0 schema)";

  private final WeatherProperties properties;
  private final Clock clock;

  public LocalWeatherStandInAdapter(WeatherProperties properties, Clock clock) {
    this.properties = Objects.requireNonNull(properties, "properties must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  @Override
  public Map<String, WeatherObservation> fetchLatestObservations() {
    Instant now = clock.instant();
    Instant observed = now.minusSeconds(120);
    double baseQnh = properties.getLocalQnhHpa();

    Map<String, WeatherObservation> observations = new LinkedHashMap<>();
    observations.put(
        WeatherCatalogService.STATION_KASTRUP,
        new WeatherObservation(
            WeatherCatalogService.STATION_KASTRUP,
            "Københavns Lufthavn (EKCH)",
            55.6159,
            12.6454,
            baseQnh,
            14.0,
            270.0,
            10_000.0,
            45.0,
            6.5,
            observed,
            now,
            SOURCE_NAME,
            true));
    observations.put(
        WeatherCatalogService.STATION_ROSKILDE,
        new WeatherObservation(
            WeatherCatalogService.STATION_ROSKILDE,
            "Roskilde Lufthavn (EKRK)",
            55.5856,
            12.1314,
            baseQnh - 0.3,
            12.0,
            265.0,
            9_500.0,
            50.0,
            6.0,
            observed,
            now,
            SOURCE_NAME,
            true));
    observations.put(
        WeatherCatalogService.STATION_ESBJERG,
        new WeatherObservation(
            WeatherCatalogService.STATION_ESBJERG,
            "Esbjerg Lufthavn (EKEB)",
            55.5259,
            8.5534,
            baseQnh - 1.2,
            18.5,
            275.0,
            8_000.0,
            65.0,
            7.2,
            observed,
            now,
            SOURCE_NAME,
            true));
    observations.put(
        WeatherCatalogService.STATION_THYBORON,
        new WeatherObservation(
            WeatherCatalogService.STATION_THYBORON,
            "Thyborøn (North Sea Coast)",
            56.7069,
            8.2188,
            baseQnh - 1.8,
            22.0,
            280.0,
            7_500.0,
            75.0,
            7.8,
            observed,
            now,
            SOURCE_NAME,
            true));
    return observations;
  }
}
