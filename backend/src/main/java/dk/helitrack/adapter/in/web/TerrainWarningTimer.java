package dk.helitrack.adapter.in.web;

import dk.helitrack.application.terrain.TerrainWarningService;
import java.util.Objects;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs the terrain warnings once per second (Sub-Task 3.4.3). */
@Component
@EnableScheduling
class TerrainWarningTimer {

  private final TerrainWarningService service;

  TerrainWarningTimer(TerrainWarningService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  @Scheduled(fixedDelayString = "PT1S")
  void update() {
    service.update();
  }
}
