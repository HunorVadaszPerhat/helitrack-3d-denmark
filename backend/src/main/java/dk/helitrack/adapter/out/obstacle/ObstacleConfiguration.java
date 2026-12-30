package dk.helitrack.adapter.out.obstacle;

import dk.helitrack.adapter.out.persistence.PostGisObstacleRepository;
import dk.helitrack.application.obstacle.HoistExceptionRegistry;
import dk.helitrack.application.obstacle.ObstacleCatalogService;
import dk.helitrack.application.obstacle.ObstacleClearanceService;
import dk.helitrack.application.obstacle.ObstacleRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Spring configuration wiring wind turbine obstacle persistence, catalog, clearance, and hoist
 * exception services (2.6.1–2.6.4).
 */
@Configuration
public class ObstacleConfiguration {

  @Bean
  ObstacleRepository obstacleRepository(JdbcTemplate jdbcTemplate) {
    return new PostGisObstacleRepository(jdbcTemplate);
  }

  @Bean
  HoistExceptionRegistry hoistExceptionRegistry() {
    return new HoistExceptionRegistry();
  }

  @Bean
  ObstacleCatalogService obstacleCatalogService(ObstacleRepository obstacleRepository) {
    return new ObstacleCatalogService(obstacleRepository);
  }

  @Bean
  ObstacleClearanceService obstacleClearanceService(
      ObstacleRepository obstacleRepository, HoistExceptionRegistry hoistExceptionRegistry) {
    return new ObstacleClearanceService(obstacleRepository, hoistExceptionRegistry);
  }
}
