package dk.helitrack.application.airspace;

import dk.helitrack.domain.airspace.AirspaceVolume;
import dk.helitrack.domain.release.ReleaseLabel;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;

/**
 * Application service managing cycle-aware AIRAC airspace loading and temporal queries (Sub-Task
 * 2.5.2; {@code HT-AIR-03}). Each query is for a clearance (Sub-Task 3.6.3).
 */
public class AirspaceCatalogService {

  private final AirspaceRepository repository;
  private final Clock clock;
  private final TemporaryActivationRegistry activationRegistry;

  public AirspaceCatalogService(AirspaceRepository repository, Clock clock) {
    this(repository, clock, new TemporaryActivationRegistry());
  }

  public AirspaceCatalogService(
      AirspaceRepository repository,
      Clock clock,
      TemporaryActivationRegistry activationRegistry) {
    this.repository = Objects.requireNonNull(repository, "repository must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.activationRegistry =
        Objects.requireNonNull(activationRegistry, "activationRegistry must not be null");
  }

  /** Pre-loads or loads an AIRAC dataset while preserving all historical cycles. */
  public int loadCycle(List<AirspaceVolume> volumes) {
    Objects.requireNonNull(volumes, "volumes must not be null");
    if (volumes.isEmpty()) {
      throw new IllegalArgumentException("AIRAC cycle must contain at least one airspace volume");
    }
    return repository.loadCycle(volumes);
  }

  /** Returns airspace volumes valid right now according to the service clock. */
  public List<AirspaceVolume> currentVolumes(ReleaseLabel clearance) {
    return repository.findValidAt(clock.instant(), clearance);
  }

  /** Returns airspace volumes valid at a specific historical, current, or future UTC instant. */
  public List<AirspaceVolume> volumesValidAt(Instant instant, ReleaseLabel clearance) {
    Objects.requireNonNull(instant, "instant must not be null");
    return repository.findValidAt(instant, clearance);
  }

  /** Returns airspace volumes valid on a specific UTC calendar date. */
  public List<AirspaceVolume> volumesValidOn(LocalDate date, ReleaseLabel clearance) {
    Objects.requireNonNull(date, "date must not be null");
    return repository.findValidOn(date, clearance);
  }

  /**
   * Returns airspace volumes that are valid AND active (either by standing schedule or temporary
   * manual/NOTAM activation) at {@code instant}.
   */
  public List<AirspaceVolume> activeVolumesAt(Instant instant, ReleaseLabel clearance) {
    Objects.requireNonNull(instant, "instant must not be null");
    LocalDate date = instant.atZone(ZoneOffset.UTC).toLocalDate();
    return repository.findValidOn(date, clearance).stream()
        .filter(
            v ->
                v.activity().isActiveAt(instant)
                    || activationRegistry.isTemporarilyActive(v.designator(), instant))
        .toList();
  }

  /** Lists all stored AIRAC cycles in chronological order. */
  public List<String> loadedCycles(ReleaseLabel clearance) {
    return repository.listLoadedCycles(clearance);
  }
}
