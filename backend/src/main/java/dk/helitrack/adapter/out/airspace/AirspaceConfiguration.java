package dk.helitrack.adapter.out.airspace;

import dk.helitrack.adapter.out.persistence.PostGisAirspaceDetector;
import dk.helitrack.adapter.out.persistence.PostGisAirspaceRepository;
import dk.helitrack.application.airspace.AirspaceCatalogService;
import dk.helitrack.application.airspace.AirspaceDetectionPort;
import dk.helitrack.application.airspace.AirspaceRepository;
import dk.helitrack.domain.airspace.AirspaceAlertStateMachine;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Spring configuration wiring {@link AirspaceDatasetLoader}, {@link PostGisAirspaceRepository},
 * {@link PostGisAirspaceDetector}, {@link AirspaceCatalogService}, and {@link
 * AirspaceAlertStateMachine} (Sub-Tasks 2.5.1–2.5.4).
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
  AirspaceDetectionPort airspaceDetectionPort(JdbcTemplate jdbcTemplate) {
    return new PostGisAirspaceDetector(jdbcTemplate);
  }

  @Bean
  AirspaceCatalogService airspaceCatalogService(AirspaceRepository repository, Clock clock) {
    return new AirspaceCatalogService(repository, clock);
  }

  @Bean
  AirspaceAlertStateMachine airspaceAlertStateMachine(Clock clock) {
    return new AirspaceAlertStateMachine(
        AirspaceAlertStateMachine.DEFAULT_EXIT_HYSTERESIS_METRES,
        AirspaceAlertStateMachine.DEFAULT_MIN_EXIT_DWELL,
        clock);
  }
}
