package dk.helitrack.application.obstacle;

import dk.helitrack.domain.obstacle.AircraftObstacleClearance;
import dk.helitrack.domain.obstacle.ClearanceMargins;
import dk.helitrack.domain.obstacle.HoistException;
import dk.helitrack.domain.obstacle.ObstacleClearanceResult;
import dk.helitrack.domain.obstacle.TurbineObstacleGeometry;
import dk.helitrack.domain.obstacle.TurbineSpatialIndex;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Application service maintaining an in-memory {@link TurbineSpatialIndex} over all offshore wind
 * turbines and evaluating 3D track clearance with per-(aircraft, turbine) hoist exceptions
 * (Sub-Tasks 2.6.3 & 2.6.4; {@code HT-OBS-01}, {@code HT-OBS-03}).
 */
public class ObstacleClearanceService {

  private final ObstacleRepository repository;
  private final HoistExceptionRegistry hoistExceptionRegistry;
  private volatile TurbineSpatialIndex cachedIndex;

  public ObstacleClearanceService(ObstacleRepository repository) {
    this(repository, new HoistExceptionRegistry());
  }

  public ObstacleClearanceService(
      ObstacleRepository repository, HoistExceptionRegistry hoistExceptionRegistry) {
    this.repository = Objects.requireNonNull(repository, "repository must not be null");
    this.hoistExceptionRegistry =
        Objects.requireNonNull(hoistExceptionRegistry, "hoistExceptionRegistry must not be null");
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

  /**
   * Evaluates a specific aircraft against all nearby offshore turbines at {@code at}, applying any
   * active {@link HoistException} that matches this exact aircraft and turbine ({@code HT-OBS-03}).
   */
  public List<AircraftObstacleClearance> evaluateTrackForAircraft(
      String icao24,
      double latitude,
      double longitude,
      double altitudeMslMetres,
      Instant at,
      ClearanceMargins margins) {
    if (icao24 == null || icao24.isBlank()) {
      throw new IllegalArgumentException("icao24 must not be blank");
    }
    Objects.requireNonNull(at, "at must not be null");
    String normalizedIcao = icao24.trim().toUpperCase();
    return evaluateTrack(latitude, longitude, altitudeMslMetres, margins).stream()
        .map(
            result -> {
              String gsrn = result.obstacle().turbine().gsrnId();
              Optional<HoistException> activeException =
                  hoistExceptionRegistry.findActiveException(normalizedIcao, gsrn, at);
              boolean muted = result.breached() && activeException.isPresent();
              boolean alertActive = result.breached() && !muted;
              return new AircraftObstacleClearance(
                  normalizedIcao,
                  result,
                  alertActive,
                  muted,
                  muted ? activeException.get().id() : null);
            })
        .toList();
  }
}
