package dk.helitrack.adapter.in.opensky;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Spring wiring for the OpenSky credit-budgeted polling scheduler (Sub-Task 1.3.3). */
@Configuration
@EnableConfigurationProperties(OpenSkySchedulerProperties.class)
public class OpenSkySchedulerConfiguration {

  @Bean
  @ConditionalOnMissingBean
  OpenSkyCreditBudgetStore openSkyCreditBudgetStore(OpenSkySchedulerProperties properties) {
    return new AtomicFileCreditBudgetStore(properties.stateFile());
  }

  @Bean
  OpenSkyCreditBudgetScheduler openSkyCreditBudgetScheduler(
      OpenSkyStateClient stateClient,
      OpenSkyApiProperties apiProperties,
      OpenSkySchedulerProperties schedulerProperties,
      OpenSkyCreditBudgetStore budgetStore,
      OpenSkyFeedHealthMonitor feedHealthMonitor,
      MeterRegistry meterRegistry,
      Clock clock) {
    return new OpenSkyCreditBudgetScheduler(
        stateClient,
        apiProperties.boundingBox(),
        schedulerProperties,
        budgetStore,
        feedHealthMonitor,
        meterRegistry,
        clock);
  }

  /**
   * Optional background ticker enabled only when {@code helitrack.opensky.scheduler.enabled=true}
   * so simulator mode and automated tests never trigger unsolicited outbound HTTP calls.
   */
  @Configuration
  @EnableScheduling
  @ConditionalOnProperty(
      prefix = "helitrack.opensky.scheduler",
      name = "enabled",
      havingValue = "true")
  static class LivePollingLoopConfiguration {

    private final OpenSkyCreditBudgetScheduler scheduler;

    LivePollingLoopConfiguration(OpenSkyCreditBudgetScheduler scheduler) {
      this.scheduler = scheduler;
    }

    @Scheduled(fixedDelayString = "${helitrack.opensky.scheduler.tick-delay-ms:1000}")
    void tick() {
      scheduler.pollIfDue();
    }
  }
}
