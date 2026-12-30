package dk.helitrack.adapter.out.airspace;

import dk.helitrack.adapter.out.persistence.PostGisAirspaceRepository;
import dk.helitrack.application.airspace.AirspaceCatalogService;
import dk.helitrack.application.airspace.AirspaceRepository;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Spring configuration wiring {@link AirspaceDatasetLoader}, {@link PostGisAirspaceRepository},
 * and {@link AirspaceCatalogService} (Sub-Tasks 2.5.1 and 2.5.2).
 */
@Configuration
public class AirspaceConfiguration {

  @Bean
  AirspaceDatasetLoader airspaceDatasetLoader() {
    return new AirspaceDatasetLoader();
  }

  @Bean
  AirspaceRepository airspaceRepository(JdbcTemplate jdbcTemplate) {
    return new PostGisAirspaceRepository(jdbcTemplate);
  }

  @Bean
  AirspaceCatalogService airspaceCatalogService(AirspaceRepository repository, Clock clock) {
    return new AirspaceCatalogService(repository, clock);
  }
}
