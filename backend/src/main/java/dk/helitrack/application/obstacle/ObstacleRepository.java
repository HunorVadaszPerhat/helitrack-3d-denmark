package dk.helitrack.application.obstacle;

import dk.helitrack.domain.obstacle.WindTurbine;
import java.util.List;
import java.util.Optional;

/** Outbound persistence port for offshore wind turbine obstacles (Sub-Task 2.6.1). */
public interface ObstacleRepository {

  /** Upserts a batch of validated wind turbines and returns the number of rows persisted. */
  int saveAll(List<WindTurbine> turbines);

  /** Returns all persisted offshore wind turbines ordered by farm name and GSRN ID. */
  List<WindTurbine> findAllOffshore();

  /** Finds one wind turbine by its Danish GSRN identifier. */
  Optional<WindTurbine> findByGsrnId(String gsrnId);

  /** Returns the total number of persisted turbine obstacles. */
  int count();
}
