package dk.helitrack.application.traffic;

import dk.helitrack.domain.airpicture.IdentityChange;
import java.util.List;
import java.util.UUID;

/** Port to the permanent record of identity changes (Sub-Task 3.3.3). Entries never change. */
public interface IdentityLog {

  /** Stores all changes or, if this throws, none of them. */
  void append(List<IdentityChange> changes);

  /** All changes of one track, oldest first. */
  List<IdentityChange> findByTrack(UUID trackId);
}
