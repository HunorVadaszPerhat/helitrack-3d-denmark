package dk.helitrack.adapter.out.weather;

import dk.helitrack.application.altimetry.RegionalAltimetryService;
import dk.helitrack.application.weather.WeatherCatalogService;
import dk.helitrack.application.weather.WeatherObservationPort;
import dk.helitrack.domain.altimetry.CoarseDanishTerrainService;
import dk.helitrack.domain.altimetry.DanishGeoidService;
import java.time.Clock;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Spring configuration wiring {@link WeatherObservationPort} (live DMI Open Data vs offline local
 * stand-in), {@link WeatherCatalogService}, {@link RegionalAltimetryService}, {@link
 * DanishGeoidService}, and {@link CoarseDanishTerrainService} (Sub-Tasks 2.4.1–2.4.4).
 */
@Configuration
@EnableConfigurationProperties(WeatherProperties.class)
public class WeatherAdapterConfiguration {

  private static final Logger log = LoggerFactory.getLogger(WeatherAdapterConfiguration.class);

  private static final int WEATHER_REFRESH_MINUTES = 10;

  @Bean
  WeatherObservationPort weatherObservationPort(
      WeatherProperties properties, RestClient.Builder restClientBuilder, Clock clock) {
    if ("dmi".equalsIgnoreCase(properties.getSource())) {
      SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
      factory.setConnectTimeout((int) properties.getConnectTimeout().toMillis());
      factory.setReadTimeout((int) properties.getReadTimeout().toMillis());
      RestClient restClient = restClientBuilder.requestFactory(factory).build();
      return new DmiOpenDataWeatherAdapter(restClient, properties, clock);
    }
    return new LocalWeatherStandInAdapter(properties, clock);
  }

  @Bean
  WeatherCatalogService weatherCatalogService(WeatherObservationPort port, Clock clock) {
    WeatherCatalogService service = new WeatherCatalogService(port, clock);
    service.refresh();
    return service;
  }

  /**
   * Loads new observations every 10 minutes (Sub-Task 3.4.3). Air pressure older than an hour does
   * not correct altitudes any more. It has a thread of its own, because DMI may take a minute to
   * answer.
   */
  @Bean(destroyMethod = "shutdownNow")
  ScheduledExecutorService weatherRefresher(WeatherCatalogService weatherCatalogService) {
    ScheduledExecutorService executor =
        Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().name("weather-refresh").factory());
    executor.scheduleWithFixedDelay(
        () -> {
          try {
            weatherCatalogService.refresh();
          } catch (RuntimeException ex) {
            log.warn("The weather could not be refreshed: {}", ex.getMessage());
          }
        },
        WEATHER_REFRESH_MINUTES,
        WEATHER_REFRESH_MINUTES,
        TimeUnit.MINUTES);
    return executor;
  }

  @Bean
  RegionalAltimetryService regionalAltimetryService(
      WeatherCatalogService weatherCatalogService, Clock clock) {
    return new RegionalAltimetryService(weatherCatalogService, clock);
  }

  @Bean
  DanishGeoidService danishGeoidService() {
    return new DanishGeoidService();
  }

  @Bean
  CoarseDanishTerrainService coarseDanishTerrainService() {
    return new CoarseDanishTerrainService();
  }
}
