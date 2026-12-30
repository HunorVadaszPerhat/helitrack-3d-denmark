package dk.helitrack.adapter.in.simulator;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuration of the simulated traffic source under {@code helitrack.simulator.*} (Sub-Task
 * 1.4.3).
 *
 * @param scenarios scenario ids to run; empty selects all five built-in Danish scenarios
 * @param sensor receiver imperfections, see {@link SensorModelProperties}
 */
@ConfigurationProperties(prefix = "helitrack.simulator")
public record SimulatorProperties(
    List<String> scenarios, @DefaultValue SensorModelProperties sensor) {

  public SimulatorProperties {
    scenarios = scenarios == null ? List.of() : List.copyOf(scenarios);
    sensor = sensor != null ? sensor : SensorModelProperties.defaults();
  }
}
