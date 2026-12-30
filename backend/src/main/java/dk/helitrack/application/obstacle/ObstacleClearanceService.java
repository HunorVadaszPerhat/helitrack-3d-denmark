package dk.helitrack.application.obstacle;

import dk.helitrack.domain.obstacle.ClearanceMargins;
import dk.helitrack.domain.obstacle.ObstacleClearanceResult;
import dk.helitrack.domain.obstacle.TurbineObstacleGeometry;
import dk.helitrack.domain.obstacle.TurbineSpatialIndex;
import java.util.List;
import java.util.Objects;

/**
 * Application service maintaining an in-memory {@link TurbineSpatialIndex} over all offshore wind
 * turbines and evaluating 3D track clearance (Sub-Task 2.6.3; {@code HT-OBS-01}).
 */
public class ObstacleClearanceService {

  private final ObstacleRepository repository;
  private volatile TurbineSpatialIndex cachedIndex;

  public ObstacleClearanceService(ObstacleRepository repository) {
    this.repository = Objects.requireNonNull(repository, "repository must not be null");
  }

  /** Rebuilds the in-memory spatial index from all persisted offshore turbines. */
  public int refreshIndex() {
    List<TurbineObstacleGeometry> geometries =
        repository.findAllOffshore().stream().map(TurbineObstacleGeometry::from).toList();
    this.cachedIndex = TurbineSpatialIndex.build(geometries);
    return geometries.size();
  }

  /** Evaluates a track against all offshore turbines using default offshore helicopter margins. */
  public List<ObstacleClearanceResult> evaluateTrack(
      double latitude, double longitude, double altitudeMslMetres) {
    return evaluateTrack(latitude, longitude, altitudeMslMetres, ClearanceMargins.defaultOffshore());
  }

  /** Evaluates a track against all offshore turbines using custom horizontal/vertical margins. */
  public List<ObstacleClearanceResult> evaluateTrack(
      double latitude, double longitude, double altitudeMslMetres, ClearanceMargins margins) {
    TurbineSpatialIndex index = this.cachedIndex;
    if (index == null) {
      refreshIndex();
      index = this.cachedIndex;
    }
    return index.evaluateTrack(latitude, longitude, altitudeMslMetres, margins);
  }
}
