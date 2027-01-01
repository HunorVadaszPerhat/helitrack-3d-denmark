package dk.helitrack.application.traffic;

import dk.helitrack.domain.airpicture.IdentityChange;
import dk.helitrack.domain.airpicture.IdentityRules;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Keeps identity changes in memory, and can play a database that is down. */
public final class FakeIdentityLog implements IdentityLog {

  public final List<IdentityChange> changes = new ArrayList<>();
  public boolean down;

  /** A service with no friendly addresses, for tests about something else. */
  public static IdentityService serviceFor(TrackStore store, Clock clock) {
    return new IdentityService(store, new IdentityRules(Set.of()), new FakeIdentityLog(), clock);
  }

  @Override
  public void append(List<IdentityChange> added) {
    if (down) {
      throw new IllegalStateException("database is down");
    }
    changes.addAll(added);
  }

  @Override
  public List<IdentityChange> findByTrack(UUID trackId) {
    if (down) {
      throw new IllegalStateException("database is down");
    }
    return changes.stream().filter(change -> change.trackId().equals(trackId)).toList();
  }
}
