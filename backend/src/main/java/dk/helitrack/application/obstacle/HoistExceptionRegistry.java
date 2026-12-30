package dk.helitrack.application.obstacle;

import dk.helitrack.domain.obstacle.HoistException;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe registry of approved time-limited turbine hoist exceptions (Sub-Task 2.6.4; {@code
 * HT-OBS-03}).
 *
 * <p>Exceptions expire automatically at {@link HoistException#expiresAt()} without operator
 * intervention and never cover a second aircraft or a second turbine.
 */
public class HoistExceptionRegistry {

  private final Map<String, HoistException> exceptions = new ConcurrentHashMap<>();

  /** Approves and registers a time-limited hoist exception for one aircraft and one turbine. */
  public HoistException approve(
      String icao24,
      String turbineGsrnId,
      Instant validFrom,
      Instant expiresAt,
      String approvedBy,
      String reason) {
    String id = "HOIST-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    HoistException exception =
        new HoistException(id, icao24, turbineGsrnId, validFrom, expiresAt, approvedBy, reason);
    exceptions.put(exception.id(), exception);
    return exception;
  }

  /** Revokes a hoist exception before its scheduled expiry. Returns {@code true} if removed. */
  public boolean revoke(String id) {
    if (id == null || id.isBlank()) {
      return false;
    }
    return exceptions.remove(id.trim()) != null;
  }

  /**
   * Returns the active {@link HoistException} covering {@code (icao24, turbineGsrnId)} at {@code
   * at}, if any.
   */
  public Optional<HoistException> findActiveException(
      String icao24, String turbineGsrnId, Instant at) {
    Objects.requireNonNull(at, "at must not be null");
    return exceptions.values().stream()
        .filter(e -> e.covers(icao24, turbineGsrnId, at))
        .min(Comparator.comparing(HoistException::expiresAt));
  }

  /** Lists all hoist exceptions currently active at {@code at}. */
  public List<HoistException> listActiveAt(Instant at) {
    Objects.requireNonNull(at, "at must not be null");
    return exceptions.values().stream()
        .filter(e -> e.isActiveAt(at))
        .sorted(Comparator.comparing(HoistException::validFrom))
        .toList();
  }

  /** Lists all registered hoist exceptions ordered by start time. */
  public List<HoistException> listAll() {
    return exceptions.values().stream()
        .sorted(Comparator.comparing(HoistException::validFrom))
        .toList();
  }

  /** Clears all hoist exceptions (intended for test isolation). */
  public void clear() {
    exceptions.clear();
  }
}
