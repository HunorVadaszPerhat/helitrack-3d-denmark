package dk.helitrack.application.altimetry;

import dk.helitrack.application.live.AirspaceRegion;
import dk.helitrack.application.weather.WeatherCatalogService;
import dk.helitrack.domain.altimetry.AltimetryCorrection;
import dk.helitrack.domain.altimetry.StandardAtmosphereAltimetry;
import dk.helitrack.domain.model.PressureAltitude;
import dk.helitrack.domain.weather.RegionalWeatherSnapshot;
import dk.helitrack.domain.weather.WeatherObservation;
import java.time.Clock;
import java.util.Objects;
import java.util.Optional;

/**
 * Application service resolving local Danish QNH from {@link WeatherCatalogService} and converting
 * transponder pressure altitude into QNH-corrected MSL altitude (Sub-Task 2.4.2; {@code HT-ALT-02},
 * {@code HT-ALT-03}).
 */
public class RegionalAltimetryService {

  private final WeatherCatalogService weatherCatalogService;
  private final Clock clock;

  public RegionalAltimetryService(WeatherCatalogService weatherCatalogService, Clock clock) {
    this.weatherCatalogService =
        Objects.requireNonNull(weatherCatalogService, "weatherCatalogService must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  /** Corrects pressure altitude using the current observation for an explicit airspace region. */
  public AltimetryCorrection correctForRegion(
      PressureAltitude pressureAltitude, AirspaceRegion region) {
    Objects.requireNonNull(pressureAltitude, "pressureAltitude must not be null");
    Objects.requireNonNull(region, "region must not be null");
    WeatherObservation observation =
        weatherCatalogService
            .forRegion(region)
            .map(RegionalWeatherSnapshot::observation)
            .orElse(null);
    return StandardAtmosphereAltimetry.correct(pressureAltitude, observation, clock.instant());
  }

  /**
   * Corrects pressure altitude for a WGS-84 position by selecting the most specific operational
   * Danish airspace region containing that point.
   */
  public AltimetryCorrection correctAtPosition(
      PressureAltitude pressureAltitude, double latitude, double longitude) {
    AirspaceRegion region = resolveRegion(latitude, longitude);
    return correctForRegion(pressureAltitude, region);
  }

  /** The weather at a place, or nothing if it is more than an hour old. */
  public Optional<WeatherObservation> observationAt(double latitude, double longitude) {
    return weatherCatalogService
        .forRegion(resolveRegion(latitude, longitude))
        .map(RegionalWeatherSnapshot::observation)
        .filter(observation -> !observation.isPressureStale(clock.instant()));
  }

  static AirspaceRegion resolveRegion(double latitude, double longitude) {
    if (AirspaceRegion.ZEALAND.contains(latitude, longitude)) {
      return AirspaceRegion.ZEALAND;
    }
    if (AirspaceRegion.JUTLAND.contains(latitude, longitude)) {
      return AirspaceRegion.JUTLAND;
    }
    if (AirspaceRegion.NORTH_SEA.contains(latitude, longitude)) {
      return AirspaceRegion.NORTH_SEA;
    }
    return AirspaceRegion.DENMARK;
  }
}
