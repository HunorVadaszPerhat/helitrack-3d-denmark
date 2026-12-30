package dk.helitrack.adapter.in.simulator;

import java.time.Instant;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuration of the simulated traffic source under {@code helitrack.simulator.*} (Sub-Tasks
 * 1.4.3 and 1.4.4).
 *
 * @param scenarios scenario ids to run; empty selects all five built-in Danish scenarios
 * @param speedMultiplier simulation time acceleration in [1.0, 60.0] (default 1.0)
 * @param startTime optional fixed UTC start instant for repeatable runs (null uses startup time)
 * @param sensor receiver imperfections and RNG seed, see {@link SensorModelProperties}
 */
@ConfigurationProperties(prefix = "helitrack.simulator")
public record SimulatorProperties(
    List<String> scenarios,
    @DefaultValue("1.0") double speedMultiplier,
    Instant startTime,
    @DefaultValue SensorModelProperties sensor) {

  public SimulatorProperties {
    scenarios = scenarios == null ? List.of() : List.copyOf(scenarios);
    SimulationClock.validateSpeedMultiplier(speedMultiplier);
    sensor = sensor != null ? sensor : SensorModelProperties.defaults();
  }
}
