package dk.helitrack.adapter.in.simulator;

import dk.helitrack.adapter.in.opensky.OpenSkyApiProperties;
import dk.helitrack.adapter.in.opensky.OpenSkyStateClient;
import dk.helitrack.adapter.in.opensky.OpenSkyStateVectorMapper;
import dk.helitrack.domain.model.RejectionCounter;
import dk.helitrack.domain.model.SurveillanceSource;
import io.micrometer.core.instrument.MeterRegistry;
import java.io.IOException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the simulated traffic source when {@code helitrack.traffic.source=simulator} (the default)
 * (Sub-Task 1.4.3).
 *
 * <p>Together with the live-only beans in {@code OpenSkyApiConfiguration}, which are active for
 * {@code helitrack.traffic.source=opensky}, exactly one {@link OpenSkyStateClient} exists at any
 * time. Switching between live and simulated traffic is therefore a single configuration value;
 * no consumer code changes.
 */
@Configuration
@EnableConfigurationProperties(SimulatorProperties.class)
@ConditionalOnProperty(
    prefix = "helitrack.traffic",
    name = "source",
    havingValue = "simulator",
    matchIfMissing = true)
public class SimulatorTrafficConfiguration {

  /** Source id stamped on every simulated report next to its {@code SIMULATED} provenance. */
  public static final String SIMULATED_SOURCE_ID = "helitrack-simulator";

  @Bean
  OpenSkyStateVectorMapper simulatedStateVectorMapper(MeterRegistry meterRegistry) {
    return new OpenSkyStateVectorMapper(
        SurveillanceSource.simulated(SIMULATED_SOURCE_ID), new RejectionCounter(), meterRegistry);
  }

  @Bean
  SensorModel simulatedSensorModel(SimulatorProperties properties) {
    return new SensorModel(properties.sensor(), new Random(properties.sensor().seed()));
  }

  @Bean
  OpenSkyStateClient simulatedStateClient(
      SimulatorProperties properties,
      SensorModel sensorModel,
      OpenSkyStateVectorMapper simulatedStateVectorMapper,
      OpenSkyApiProperties apiProperties,
      Clock clock) {
    return new SimulatedOpenSkyStateClient(
        loadScenarios(properties.scenarios()),
        sensorModel,
        simulatedStateVectorMapper,
        clock,
        apiProperties.boundingBox());
  }

  private static List<ScenarioDefinition> loadScenarios(List<String> requestedIds) {
    try {
      if (requestedIds.isEmpty()) {
        return DanishScenarioCatalog.loadAll();
      }
      List<ScenarioDefinition> selected = new ArrayList<>();
      for (String id : requestedIds) {
        selected.add(DanishScenarioCatalog.loadById(id));
      }
      return selected;
    } catch (IOException ex) {
      throw new IllegalStateException("Cannot load simulator scenarios", ex);
    }
  }
}
