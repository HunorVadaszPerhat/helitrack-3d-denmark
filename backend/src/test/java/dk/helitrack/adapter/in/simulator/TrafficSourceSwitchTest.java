package dk.helitrack.adapter.in.simulator;

import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.adapter.in.opensky.OpenSkyApiConfiguration;
import dk.helitrack.adapter.in.opensky.OpenSkyCreditBudgetScheduler;
import dk.helitrack.adapter.in.opensky.OpenSkyFeedHealthMonitor;
import dk.helitrack.adapter.in.opensky.OpenSkySchedulerConfiguration;
import dk.helitrack.adapter.in.opensky.OpenSkyStateClient;
import dk.helitrack.adapter.in.opensky.OpenSkyStateVectorMapper;
import dk.helitrack.adapter.in.opensky.OpenSkyTokenProvider;
import dk.helitrack.adapter.in.opensky.RetryingOpenSkyStateClient;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/**
 * Proves the Done-when of Sub-Task 1.4.3: swapping live for simulated traffic needs only
 * configuration. The real application.yaml and the real configuration classes are loaded; the
 * single property {@code helitrack.traffic.source} decides which {@link OpenSkyStateClient}
 * exists, while the scheduler and feed monitor stay wired the same way in both modes.
 */
class TrafficSourceSwitchTest {

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withInitializer(new ConfigDataApplicationContextInitializer())
          .withUserConfiguration(
              SupportBeans.class,
              OpenSkyApiConfiguration.class,
              OpenSkySchedulerConfiguration.class,
              SimulatorTrafficConfiguration.class)
          .withPropertyValues("spring.config.import=");

  @Test
  void defaultConfigurationUsesTheSimulator() {
    runner.run(
        context -> {
          assertThat(context).hasNotFailed();
          assertThat(context.getBean(OpenSkyStateClient.class))
              .isInstanceOf(SimulatedOpenSkyStateClient.class);
          assertThat(context).doesNotHaveBean("openSkyStateVectorMapper");
          assertThat(context).hasSingleBean(OpenSkyCreditBudgetScheduler.class);
          assertThat(context).hasSingleBean(OpenSkyFeedHealthMonitor.class);
          assertThat(context.getBean(SimulatedOpenSkyStateClient.class).flightCount()).isZero();
        });
  }

  @Test
  void simulatorValueSelectsTheSimulatedClient() {
    runner
        .withPropertyValues("helitrack.traffic.source=simulator")
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context.getBean(OpenSkyStateClient.class))
                  .isInstanceOf(SimulatedOpenSkyStateClient.class);
              assertThat(context).hasSingleBean(OpenSkyStateVectorMapper.class);
            });
  }

  @Test
  void openskyValueSelectsTheLiveClientWithoutTouchingAnyOtherSetting() {
    runner
        .withPropertyValues("helitrack.traffic.source=opensky")
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context.getBean(OpenSkyStateClient.class))
                  .isInstanceOf(RetryingOpenSkyStateClient.class);
              assertThat(context).doesNotHaveBean(SimulatedOpenSkyStateClient.class);
              assertThat(context).hasSingleBean(OpenSkyCreditBudgetScheduler.class);
              assertThat(context).hasSingleBean(OpenSkyFeedHealthMonitor.class);
            });
  }

  @Test
  void schedulerPollsTheSimulatedFeedThroughTheNormalContract() {
    runner
        .withPropertyValues("helitrack.simulator.scenarios=roskilde-circuits")
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context.getBean(SimulatedOpenSkyStateClient.class).flightCount())
                  .isZero();
              assertThat(context.getBean(OpenSkyCreditBudgetScheduler.class).snapshot())
                  .isNotNull();
            });
  }

  @Test
  void simulatorSpeedMultiplierAndStartTimeBindToSimulationClock() {
    runner
        .withPropertyValues(
            "helitrack.simulator.speed-multiplier=60.0",
            "helitrack.simulator.start-time=2026-12-29T08:00:00Z")
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              SimulationClock simClock = context.getBean(SimulationClock.class);
              assertThat(simClock.speedMultiplier()).isEqualTo(60.0);
              assertThat(simClock.startTime())
                  .isEqualTo(java.time.Instant.parse("2026-12-29T08:00:00Z"));
            });
  }

  @Test
  void invalidSimulatorSpeedMultiplierFailsContextStartup() {
    runner
        .withPropertyValues("helitrack.simulator.speed-multiplier=100.0")
        .run(context -> assertThat(context).hasFailed());
  }

  @Configuration
  static class SupportBeans {

    @Bean
    Clock clock() {
      return Clock.systemUTC();
    }

    @Bean
    MeterRegistry meterRegistry() {
      return new SimpleMeterRegistry();
    }

    @Bean
    RestClient.Builder restClientBuilder() {
      return RestClient.builder();
    }

    @Bean
    OpenSkyTokenProvider tokenProvider() {
      return new OpenSkyTokenProvider() {
        @Override
        public String getAccessToken() {
          return "wiring-test";
        }

        @Override
        public void invalidate(String rejectedToken) {}
      };
    }
  }
}
