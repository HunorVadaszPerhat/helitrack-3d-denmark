package dk.helitrack.adapter.in.web;

import dk.helitrack.application.offshore.OffshoreAlertingService;
import dk.helitrack.application.offshore.OffshoreSearchService;
import dk.helitrack.domain.offshore.AlertingPhase;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;

/**
 * Runs the offshore alerting every second (Sub-Task 3.5.3), and publishes its state as metrics.
 *
 * <p>Threads of its own: the small pool for scheduled jobs could be busy, and a database that does
 * not answer must not delay a phase, or lose the last position of an aircraft (Sub-Task 3.5.4).
 */
@Component
class OffshoreAlertingTimer implements DisposableBean {

  private static final Logger log = LoggerFactory.getLogger(OffshoreAlertingTimer.class);

  static final String ACTIVE = "helitrack.offshore.flights.active";
  static final String IN_PHASE = "helitrack.offshore.flights.phase";

  private static final Duration INTERVAL = Duration.ofSeconds(1);

  private final Thread synchronizer;
  private final Thread evaluator;
  private final Thread observer;

  OffshoreAlertingTimer(
      OffshoreAlertingService service, OffshoreSearchService search, MeterRegistry metrics) {
    Gauge.builder(ACTIVE, service, source -> source.status().activeFlights())
        .description("Offshore flights that are followed")
        .register(metrics);
    for (AlertingPhase phase : AlertingPhase.values()) {
      Gauge.builder(
              IN_PHASE,
              service,
              source ->
                  source.status().inPhase().stream()
                      .filter(each -> each.assessment().current().phase() == phase)
                      .count())
          .description("Offshore flights in an alerting phase")
          .tag("phase", phase.name())
          .register(metrics);
    }
    synchronizer =
        everySecond(
            "offshore-flights",
            () -> {
              if (service.synchronize()) {
                search.synchronize();
              }
            });
    evaluator = everySecond("offshore-alerting", service::evaluate);
    observer = everySecond("offshore-positions", search::observe);
  }

  private static Thread everySecond(String name, Runnable task) {
    return Thread.ofVirtual()
        .name(name)
        .start(
            () -> {
              try {
                while (true) {
                  try {
                    task.run();
                  } catch (RuntimeException ex) {
                    // One bad round must not end the alerting for good.
                    log.error("Offshore alerting has failed, trying again", ex);
                  }
                  Thread.sleep(INTERVAL);
                }
              } catch (InterruptedException ex) {
                // The application is stopping
              }
            });
  }

  @Override
  public void destroy() {
    synchronizer.interrupt();
    evaluator.interrupt();
    observer.interrupt();
  }
}
