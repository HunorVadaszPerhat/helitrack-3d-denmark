package dk.helitrack.adapter.in.simulator;

import java.util.List;
import java.util.Objects;

/**
 * Complete validated definition of a repeatable Danish helicopter simulation scenario (Sub-Task
 * 1.4.2, HT-SIM-03).
 *
 * @param interference disturbed satellite navigation, or null for a clean scenario
 */
public record ScenarioDefinition(
    String scenarioId,
    String name,
    String description,
    boolean offshore,
    WindVector wind,
    List<ScenarioFlightPlan> flights,
    ScenarioInterference interference) {

  public ScenarioDefinition {
    if (scenarioId == null || scenarioId.isBlank()) {
      throw new IllegalArgumentException("scenarioId must not be blank");
    }
    if (name == null || name.isBlank()) {
      throw new IllegalArgumentException("name must not be blank");
    }
    description = description != null ? description.trim() : "";
    Objects.requireNonNull(wind, "wind must not be null");
    flights = List.copyOf(Objects.requireNonNull(flights, "flights must not be null"));
    if (flights.isEmpty()) {
      throw new IllegalArgumentException(
          "Scenario '" + scenarioId + "' must contain at least one flight");
    }
    scenarioId = scenarioId.trim();
    name = name.trim();
  }
}
