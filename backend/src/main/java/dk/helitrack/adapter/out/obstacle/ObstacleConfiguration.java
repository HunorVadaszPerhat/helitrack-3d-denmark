package dk.helitrack.adapter.out.obstacle;

import dk.helitrack.adapter.out.persistence.PostGisObstacleRepository;
import dk.helitrack.application.obstacle.ObstacleCatalogService;
import dk.helitrack.application.obstacle.ObstacleClearanceService;
import dk.helitrack.application.obstacle.ObstacleRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

/** Spring configuration wiring wind turbine obstacle persistence, catalog, and clearance services (2.6.1–2.6.3). */
@Configuration
public class ObstacleConfiguration {

  @Bean
  ObstacleRepository obstacleRepository(JdbcTemplate jdbcTemplate) {
    return new PostGisObstacleRepository(jdbcTemplate);
  }

  @Bean
  ObstacleCatalogService obstacleCatalogService(ObstacleRepository obstacleRepository) {
    return new ObstacleCatalogService(obstacleRepository);
  }

  @Bean
  ObstacleClearanceService obstacleClearanceService(ObstacleRepository obstacleRepository) {
    return new ObstacleClearanceService(obstacleRepository);
  }
}
