package dk.helitrack.adapter.out.airspace;

import dk.helitrack.adapter.out.persistence.PostGisAirspaceDetector;
import dk.helitrack.adapter.out.persistence.PostGisAirspaceRepository;
import dk.helitrack.application.airspace.AirspaceCatalogService;
import dk.helitrack.application.airspace.AirspaceDetectionPort;
import dk.helitrack.application.airspace.AirspaceRepository;
import dk.helitrack.application.airspace.TemporaryActivationRegistry;
import dk.helitrack.domain.airspace.AirspaceAlertStateMachine;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Spring configuration wiring {@link AirspaceDatasetLoader}, {@link PostGisAirspaceRepository},
 * {@link TemporaryActivationRegistry}, {@link PostGisAirspaceDetector}, {@link
 * AirspaceCatalogService}, and {@link AirspaceAlertStateMachine} (Sub-Tasks 2.5.1–2.5.6).
 */
@Configuration
public class AirspaceConfiguration {

  @Bean
  AirspaceDatasetLoader airspaceDatasetLoader() {
    return new AirspaceDatasetLoader();
  }

  @Bean
  TemporaryActivationRegistry temporaryActivationRegistry() {
    return new TemporaryActivationRegistry();
  }

  @Bean
  AirspaceRepository airspaceRepository(JdbcTemplate jdbcTemplate) {
    return new PostGisAirspaceRepository(jdbcTemplate);
  }

  @Bean
  AirspaceDetectionPort airspaceDetectionPort(
      JdbcTemplate jdbcTemplate, TemporaryActivationRegistry activationRegistry) {
    return new PostGisAirspaceDetector(jdbcTemplate, activationRegistry);
  }

  @Bean
  AirspaceCatalogService airspaceCatalogService(
      AirspaceRepository repository, Clock clock, TemporaryActivationRegistry activationRegistry) {
    return new AirspaceCatalogService(repository, clock, activationRegistry);
  }

  @Bean
  AirspaceAlertStateMachine airspaceAlertStateMachine(Clock clock) {
    return new AirspaceAlertStateMachine(
        AirspaceAlertStateMachine.DEFAULT_EXIT_HYSTERESIS_METRES,
        AirspaceAlertStateMachine.DEFAULT_MIN_EXIT_DWELL,
        clock);
  }
}
