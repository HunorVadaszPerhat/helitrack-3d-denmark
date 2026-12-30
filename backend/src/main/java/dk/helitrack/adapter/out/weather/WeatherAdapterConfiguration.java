package dk.helitrack.adapter.out.weather;

import dk.helitrack.application.altimetry.RegionalAltimetryService;
import dk.helitrack.application.weather.WeatherCatalogService;
import dk.helitrack.application.weather.WeatherObservationPort;
import dk.helitrack.domain.altimetry.CoarseDanishTerrainService;
import dk.helitrack.domain.altimetry.DanishGeoidService;
import java.time.Clock;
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
