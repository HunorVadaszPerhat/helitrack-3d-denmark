package dk.helitrack.application.emergency;

import dk.helitrack.application.traffic.ApiErrorCode;
import dk.helitrack.domain.emergency.EmergencyAccess;
import dk.helitrack.domain.emergency.EmergencyAccess.Review;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Access beyond the own role for a short time, with a reason, a notice and a review by somebody
 * else (Sub-Task 3.6.5).
 *
 * <p>Nothing has to happen for it to end: each request asks if the time is over. So no timer can
 * fail.
 */
public final class EmergencyAccessService {

  private static final Logger log = LoggerFactory.getLogger(EmergencyAccessService.class);

  static final int SHOWN_NOT_REVIEWED = 200;
  static final int SHOWN_REVIEWED = 20;

  /** So that not every request waits for a database that does not answer. */
  static final Duration RETRY = Duration.ofSeconds(10);

  private final EmergencyAccessLog record;
  private final Clock clock;
  private final ReentrantLock changes = new ReentrantLock();

  /** By user name. Null until the record has been read. Is replaced, never changed. */
  private volatile Map<String, EmergencyAccess> newest;

  private Instant nextAttempt = Instant.MIN;

  public EmergencyAccessService(EmergencyAccessLog record, Clock clock) {
    this.record = Objects.requireNonNull(record, "record must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  /**
   * Every request of somebody who could have it asks this.
   *
   * @param role the one that the user has now. If it has changed since, the access is over
   */
  public Optional<EmergencyAccess> activeFor(String userName, String role) {
    return Optional.ofNullable(known().get(userName))
        .filter(access -> access.role().equals(role))
        .filter(access -> access.isActive(clock.instant()));
  }

  /** For the notice to the others. */
  public List<EmergencyAccess> active() {
    Instant now = clock.instant();
    return known().values().stream()
        .filter(access -> access.isActive(now))
        .sorted(Comparator.comparing(EmergencyAccess::number))
        .toList();
  }

  public EmergencyAccess start(
      String userName, String role, String workingAs, String reason, int minutes) {
    changes.lock();
    try {
      EmergencyAccess asked =
          valid(
              () ->
                  EmergencyAccess.start(
                      userName, role, workingAs, reason, minutes, clock.instant()));
      return database(
          "The emergency access could not be recorded, so there is none",
          () -> {
            Map<String, EmergencyAccess> before = newest == null ? read() : newest;
            EmergencyAccess other = before.get(userName);
            if (other != null && other.isActive(clock.instant())) {
              throw refused("You have emergency access already, until " + other.endsAt());
            }
            EmergencyAccess access = withNumber(asked, record.start(asked));
            replace(before, access);
            log.warn(
                "Emergency access {}: {} ({}) works as {} until {}",
                access.number(),
                userName,
                role,
                workingAs,
                access.endsAt());
            return access;
          });
    } finally {
      changes.unlock();
    }
  }

  public void end(String userName) {
    changes.lock();
    try {
      Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
      EmergencyAccess access = known().get(userName);
      if (access == null || !access.isActive(now)) {
        throw refused("You have no emergency access");
      }
      // First here, so that it is over also if it cannot be recorded.
      replace(newest, ended(access, now));
      database(
          "Your emergency access is over, but this could not be recorded",
          () -> {
            record.end(access.number(), now);
            return null;
          });
      log.warn("Emergency access {} of {} was ended by the user", access.number(), userName);
    } finally {
      changes.unlock();
    }
  }

  /** What the auditor has to do, oldest first, and then what was done last. */
  public List<EmergencyAccess> queue() {
    return database(
        "The record of emergency access cannot be read",
        () -> {
          List<EmergencyAccess> queue =
              new ArrayList<>(record.notReviewed(SHOWN_NOT_REVIEWED));
          queue.addAll(record.reviewed(SHOWN_REVIEWED));
          return List.copyOf(queue);
        });
  }

  public void review(long number, String reviewer, boolean justified, String comment) {
    Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
    Review review = valid(() -> new Review(now, reviewer, justified, comment));
    database(
        "The review could not be recorded",
        () -> {
          EmergencyAccess access =
              record
                  .find(number)
                  .orElseThrow(
                      () ->
                          new EmergencyAccessException(
                              ApiErrorCode.HT_EMERGENCY_ACCESS_NOT_FOUND,
                              "There is no emergency access " + number,
                              null));
          if (access.userName().equals(reviewer)) {
            // Possible with another role since then
            throw refused("This was your own. Somebody else has to review it");
          }
          if (access.isActive(now)) {
            throw refused("It is not over yet");
          }
          if (!record.review(number, review)) {
            throw refused("Somebody has reviewed it in the meantime");
          }
          return null;
        });
  }

  /** Nobody has emergency access as long as the record cannot be read. */
  private Map<String, EmergencyAccess> known() {
    Map<String, EmergencyAccess> known = newest;
    if (known != null) {
      return known;
    }
    if (!changes.tryLock()) {
      return Map.of();
    }
    try {
      Instant now = clock.instant();
      if (newest == null && !now.isBefore(nextAttempt)) {
        nextAttempt = now.plus(RETRY);
        newest = read();
      }
    } catch (RuntimeException ex) {
      log.error("The record of emergency access cannot be read: {}", ex.getMessage());
    } finally {
      changes.unlock();
    }
    return newest == null ? Map.of() : newest;
  }

  /** After a restart, those that have begun before go on. */
  private Map<String, EmergencyAccess> read() {
    Map<String, EmergencyAccess> active = new HashMap<>();
    for (EmergencyAccess access : record.activeAt(clock.instant())) {
      active.put(access.userName(), access);
    }
    return Map.copyOf(active);
  }

  private void replace(Map<String, EmergencyAccess> before, EmergencyAccess access) {
    Instant now = clock.instant();
    Map<String, EmergencyAccess> after = new HashMap<>(before);
    after.values().removeIf(each -> !each.isActive(now));
    after.put(access.userName(), access);
    newest = Map.copyOf(after);
  }

  private static EmergencyAccess withNumber(EmergencyAccess access, long number) {
    return new EmergencyAccess(
        number,
        access.userName(),
        access.role(),
        access.workingAs(),
        access.reason(),
        access.startedAt(),
        access.endsAt(),
        null,
        null);
  }

  private static EmergencyAccess ended(EmergencyAccess access, Instant at) {
    return new EmergencyAccess(
        access.number(),
        access.userName(),
        access.role(),
        access.workingAs(),
        access.reason(),
        access.startedAt(),
        access.endsAt(),
        at,
        null);
  }

  private static EmergencyAccessException refused(String message) {
    return new EmergencyAccessException(
        ApiErrorCode.HT_EMERGENCY_ACCESS_REFUSED, message, null);
  }

  private static <T> T valid(Supplier<T> input) {
    try {
      return input.get();
    } catch (IllegalArgumentException ex) {
      throw new EmergencyAccessException(
          ApiErrorCode.HT_INVALID_EMERGENCY_ACCESS, ex.getMessage(), ex);
    }
  }

  private static <T> T database(String failed, Supplier<T> query) {
    try {
      return query.get();
    } catch (EmergencyAccessException ex) {
      throw ex;
    } catch (RuntimeException ex) {
      throw new EmergencyAccessException(
          ApiErrorCode.HT_EMERGENCY_ACCESS_UNAVAILABLE, failed, ex);
    }
  }
}
