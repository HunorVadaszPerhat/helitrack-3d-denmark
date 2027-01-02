package dk.helitrack.application.emergency;

import dk.helitrack.domain.emergency.EmergencyAccess;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** The record of every emergency access. What is in it stays as it is. */
public interface EmergencyAccessLog {

  /**
   * @return its number
   */
  long start(EmergencyAccess access);

  /** The user has ended it before its time. */
  void end(long number, Instant at);

  /**
   * @return false if somebody has reviewed it already
   */
  boolean review(long number, EmergencyAccess.Review review);

  Optional<EmergencyAccess> find(long number);

  List<EmergencyAccess> activeAt(Instant now);

  /** Oldest first, also those that are not over yet. */
  List<EmergencyAccess> notReviewed(int limit);

  /** Newest first. */
  List<EmergencyAccess> reviewed(int limit);
}
