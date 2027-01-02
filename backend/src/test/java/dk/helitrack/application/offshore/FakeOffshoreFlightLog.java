package dk.helitrack.application.offshore;

import dk.helitrack.domain.offshore.OffshoreFlight;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Keeps offshore flights in memory, and can play a database that is down. */
public final class FakeOffshoreFlightLog implements OffshoreFlightLog {

  public final List<OffshoreFlight> versions = new ArrayList<>();
  public final List<PhaseStart> phases = new ArrayList<>();
  public final List<PhaseAcknowledged> acknowledged = new ArrayList<>();
  public boolean down;

  @Override
  public boolean append(OffshoreFlight flight) {
    failIfDown();
    if (versions.stream()
        .anyMatch(old -> old.id().equals(flight.id()) && old.version() == flight.version())) {
      return false;
    }
    return versions.add(flight);
  }

  @Override
  public void recordPhase(PhaseStart phase) {
    failIfDown();
    if (phases.stream()
        .noneMatch(
            old ->
                old.flightId().equals(phase.flightId())
                    && old.start().phase() == phase.start().phase()
                    && old.start().since().equals(phase.start().since()))) {
      phases.add(phase);
    }
  }

  @Override
  public void recordAcknowledged(PhaseAcknowledged each) {
    failIfDown();
    acknowledged.add(each);
  }

  @Override
  public Optional<OffshoreFlight> findNewest(UUID id) {
    failIfDown();
    return newest().stream().filter(flight -> flight.id().equals(id)).findFirst();
  }

  @Override
  public List<OffshoreFlight> findOpenOrClosedAfter(Instant time) {
    failIfDown();
    return newest().stream()
        .filter(flight -> flight.closedAt() == null || flight.closedAt().isAfter(time))
        .toList();
  }

  private Collection<OffshoreFlight> newest() {
    Map<UUID, OffshoreFlight> newest = new LinkedHashMap<>();
    versions.forEach(flight -> newest.put(flight.id(), flight));
    return newest.values();
  }

  private void failIfDown() {
    if (down) {
      throw new IllegalStateException("database is down");
    }
  }
}
