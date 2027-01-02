package dk.helitrack.application.offshore;

import dk.helitrack.domain.offshore.SearchConditions;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Keeps the search records in memory, and can play a database that is down. */
public final class FakeSearchLog implements SearchLog {

  public final Map<UUID, SeenPosition> seen = new HashMap<>();
  public final Map<UUID, List<SearchConditions>> entries = new HashMap<>();
  public boolean down;

  @Override
  public void saveSeen(UUID flightId, SeenPosition position) {
    failIfDown();
    seen.put(flightId, position);
  }

  @Override
  public Optional<SeenPosition> findSeen(UUID flightId) {
    failIfDown();
    return Optional.ofNullable(seen.get(flightId));
  }

  @Override
  public boolean append(UUID flightId, SearchConditions conditions) {
    failIfDown();
    List<SearchConditions> all = entries.computeIfAbsent(flightId, id -> new ArrayList<>());
    if (all.stream().anyMatch(old -> old.entry() == conditions.entry())) {
      return false;
    }
    return all.add(conditions);
  }

  @Override
  public Optional<SearchConditions> findNewestConditions(UUID flightId) {
    failIfDown();
    List<SearchConditions> all = entries.getOrDefault(flightId, List.of());
    return all.isEmpty() ? Optional.empty() : Optional.of(all.getLast());
  }

  private void failIfDown() {
    if (down) {
      throw new IllegalStateException("database is down");
    }
  }
}
