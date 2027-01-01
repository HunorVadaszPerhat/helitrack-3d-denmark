package dk.helitrack.adapter.in.web;

import dk.helitrack.application.terrain.TerrainWarningService;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.terrain.TerrainRule.Kind;
import dk.helitrack.domain.terrain.TerrainRule.Level;
import io.micrometer.core.instrument.FunctionCounter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import java.util.Objects;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Runs the terrain warnings once per second (Sub-Task 3.4.3), and publishes flight hours and alerts
 * as metrics, so that the nuisance rate of the running system can be read (Sub-Task 3.4.5).
 */
@Component
@EnableScheduling
class TerrainWarningTimer {

  static final String HOURS = "helitrack.terrain.hours.watched";
  static final String ALERTS = "helitrack.terrain.alerts";

  private final TerrainWarningService service;

  TerrainWarningTimer(TerrainWarningService service, MeterRegistry metrics) {
    this.service = Objects.requireNonNull(service, "service must not be null");
    for (DataProvenance provenance : List.of(DataProvenance.LIVE, DataProvenance.SIMULATED)) {
      FunctionCounter.builder(HOURS, service, source -> source.hoursWatched(provenance))
          .description("Flight hours of aircraft with complete terrain warnings")
          .tag("provenance", provenance.name())
          .register(metrics);
      for (Kind kind : Kind.values()) {
        for (Level level : Level.values()) {
          FunctionCounter.builder(
                  ALERTS, service, source -> source.alertsRaised(provenance, kind, level))
              .description("Terrain cautions and warnings raised")
              .tag("provenance", provenance.name())
              .tag("kind", kind.name())
              .tag("level", level.name())
              .register(metrics);
        }
      }
    }
  }

  @Scheduled(fixedDelayString = "PT1S")
  void update() {
    service.update();
  }
}
