package dk.helitrack.application.airspace;

import dk.helitrack.domain.airspace.ActivationSource;
import dk.helitrack.domain.airspace.NotamParser;
import dk.helitrack.domain.airspace.TemporaryActivation;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe registry of manual and NOTAM-driven temporary airspace activation windows (Sub-Task
 * 2.5.6; {@code HT-AIR-01}).
 *
 * <p>Evaluated alongside each volume's published {@link
 * dk.helitrack.domain.airspace.ActivitySchedule} so a restricted area raises alerts strictly inside
 * its active window.
 */
public class TemporaryActivationRegistry {

  private final Map<String, TemporaryActivation> activations = new ConcurrentHashMap<>();

  /** Activates an airspace volume manually for the half-open UTC window {@code [from, until)}. */
  public TemporaryActivation activateManual(
      String designator, Instant activeFrom, Instant activeUntil, String reason) {
    String id = "MANUAL-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    String effectiveReason =
        (reason == null || reason.isBlank()) ? "Manual operator activation" : reason.trim();
    TemporaryActivation activation =
        new TemporaryActivation(
            id,
            designator,
            ActivationSource.MANUAL,
            activeFrom,
            activeUntil,
            null,
            null,
            effectiveReason,
            null);
    activations.put(activation.id(), activation);
    return activation;
  }

  /**
   * Parses an ICAO NOTAM (Q-line + B)/C) validity window) and registers the resulting temporary
   * activation.
   */
  public TemporaryActivation activateFromNotam(String notamText, String fallbackDesignator) {
    TemporaryActivation activation = NotamParser.parseActivation(notamText, fallbackDesignator);
    activations.put(activation.id(), activation);
    return activation;
  }

  /** Revokes a temporary activation by ID. Returns {@code true} if an entry was removed. */
  public boolean revoke(String id) {
    if (id == null || id.isBlank()) {
      return false;
    }
    return activations.remove(id.trim()) != null;
  }

  /** Returns {@code true} if any registered temporary activation covers {@code (designator, at)}. */
  public boolean isTemporarilyActive(String designator, Instant at) {
    Objects.requireNonNull(at, "at must not be null");
    if (designator == null || designator.isBlank()) {
      return false;
    }
    String normalized = designator.trim().toUpperCase();
    return activations.values().stream()
        .anyMatch(a -> a.designator().equals(normalized) && a.isActiveAt(at));
  }

  /** Returns the first active temporary activation covering {@code (designator, at)}, if any. */
  public Optional<TemporaryActivation> findActiveWindow(String designator, Instant at) {
    Objects.requireNonNull(at, "at must not be null");
    if (designator == null || designator.isBlank()) {
      return Optional.empty();
    }
    String normalized = designator.trim().toUpperCase();
    return activations.values().stream()
        .filter(a -> a.designator().equals(normalized) && a.isActiveAt(at))
        .min(Comparator.comparing(TemporaryActivation::activeFrom));
  }

  /** Lists all registered temporary activations ordered by start time. */
  public List<TemporaryActivation> listAll() {
    return activations.values().stream()
        .sorted(Comparator.comparing(TemporaryActivation::activeFrom))
        .toList();
  }

  /** Lists temporary activations that are active at {@code at}. */
  public List<TemporaryActivation> listActiveAt(Instant at) {
    Objects.requireNonNull(at, "at must not be null");
    return activations.values().stream()
        .filter(a -> a.isActiveAt(at))
        .sorted(Comparator.comparing(TemporaryActivation::activeFrom))
        .toList();
  }

  /** Clears all temporary activations (intended for test isolation). */
  public void clear() {
    activations.clear();
  }
}
