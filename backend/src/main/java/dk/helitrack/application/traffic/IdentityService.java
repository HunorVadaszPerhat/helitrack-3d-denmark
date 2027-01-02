package dk.helitrack.application.traffic;

import dk.helitrack.domain.airpicture.Identity;
import dk.helitrack.domain.airpicture.IdentityChange;
import dk.helitrack.domain.airpicture.IdentityRules;
import dk.helitrack.domain.airpicture.IdentityRules.Evidence;
import dk.helitrack.domain.airpicture.TrackIdentity;
import dk.helitrack.domain.airpicture.TrackIdentity.SetBy;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.Squawk;
import dk.helitrack.domain.model.TrackState;
import dk.helitrack.domain.release.ReleaseLabel;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Keeps the identity of every track, set by rule or by hand, and records each change (Sub-Task
 * 3.3.3).
 *
 * <p>The record comes first: a change that cannot be stored does not happen. If the database is
 * down, rules try again at the next round, an operator gets an error, and the rest of the air
 * picture carries on.
 */
public final class IdentityService {

  private static final Logger log = LoggerFactory.getLogger(IdentityService.class);

  private final TrackStore trackStore;
  private final IdentityRules rules;
  private final IdentityLog identityLog;
  private final Clock clock;

  /** Identity by system track number. Reading never waits for the database. */
  private final Map<Integer, Entry> entries = new ConcurrentHashMap<>();

  /** Held while a change is decided and stored. */
  private final ReentrantLock changing = new ReentrantLock();

  private boolean logAvailable = true;

  public IdentityService(
      TrackStore trackStore, IdentityRules rules, IdentityLog identityLog, Clock clock) {
    this.trackStore = Objects.requireNonNull(trackStore, "trackStore must not be null");
    this.rules = Objects.requireNonNull(rules, "rules must not be null");
    this.identityLog = Objects.requireNonNull(identityLog, "identityLog must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  private record Entry(UUID trackId, Icao24 icao24, TrackIdentity identity) {}

  /** An aircraft as all its sources together describe it. */
  private record Aircraft(int trackNumber, DataProvenance provenance, Evidence evidence) {}

  /** Current identity of a track; unknown if it has not been assessed. */
  public TrackIdentity identityOf(int trackNumber, Icao24 icao24) {
    Entry entry = entries.get(trackNumber);
    return entry != null && entry.icao24.equals(icao24)
        ? entry.identity
        : TrackIdentity.NOT_ASSESSED;
  }

  /**
   * Applies the rules to all tracks.
   *
   * @return false if the changes could not be recorded, and so were not made
   */
  public boolean applyRules() {
    changing.lock();
    try {
      Map<Integer, Aircraft> aircraft = currentAircraft();
      entries.keySet().retainAll(aircraft.keySet());

      Instant now = now();
      List<IdentityChange> changes = new ArrayList<>();
      for (Aircraft a : aircraft.values()) {
        Entry entry = entryOf(a);
        rules
            .update(entry.identity, a.evidence, now)
            .ifPresent(next -> changes.add(change(a, entry, next)));
      }
      if (!changes.isEmpty()) {
        store(changes);
      }
      if (!logAvailable) {
        log.info("Identity changes are being recorded again");
        logAvailable = true;
      }
      return true;
    } catch (RuntimeException ex) {
      if (logAvailable) { // Once per outage
        log.error("Identity changes cannot be recorded; identities stay as they are", ex);
        logAvailable = false;
      }
      return false;
    } finally {
      changing.unlock();
    }
  }

  /**
   * Sets an identity by hand. It stays until {@link #releaseToRules} or the next change by hand.
   *
   * @param icao24 address of the aircraft that the operator is looking at; must match the track, so
   *     that an old screen cannot label a different aircraft
   */
  public TrackIdentity setByHand(
      int trackNumber, String icao24, Identity identity, String reason, String operatorId) {
    return changeByHand(
        trackNumber,
        icao24,
        aircraft -> {
          if (identity == null) {
            throw new IllegalArgumentException("identity must be given");
          }
          return new TrackIdentity(identity, SetBy.OPERATOR, reason, operatorId, now());
        });
  }

  /** Ends a decision by hand, or a suspicion, and lets the rules decide from now on. */
  public TrackIdentity releaseToRules(
      int trackNumber, String icao24, String reason, String operatorId) {
    return changeByHand(
        trackNumber,
        icao24,
        aircraft -> {
          // The record has to say who let go and why, as well as what the rules made of it.
          TrackIdentity author =
              new TrackIdentity(Identity.UNKNOWN, SetBy.OPERATOR, reason, operatorId, now());
          TrackIdentity byRule = rules.assess(aircraft.evidence, now());
          String both = byRule.reason() + ". Released by operator: " + author.reason();
          return new TrackIdentity(
              byRule.identity(),
              SetBy.RULE,
              both.substring(0, Math.min(both.length(), TrackIdentity.MAX_REASON_LENGTH)),
              author.operatorId(),
              byRule.since());
        });
  }

  /** All recorded changes of a track that is active now, oldest first. */
  public List<IdentityChange> history(int trackNumber) {
    Entry entry = entries.get(trackNumber);
    if (entry == null) {
      throw notFound(trackNumber);
    }
    try {
      return identityLog.findByTrack(entry.trackId);
    } catch (RuntimeException ex) {
      throw new IdentityException(
          ApiErrorCode.HT_IDENTITY_LOG_UNAVAILABLE, "The identity record cannot be read", ex);
    }
  }

  private TrackIdentity changeByHand(
      int trackNumber, String icao24, Function<Aircraft, TrackIdentity> decision) {
    changing.lock();
    try {
      Aircraft aircraft = currentAircraft().get(trackNumber);
      if (aircraft == null) {
        throw notFound(trackNumber);
      }
      if (!aircraft.evidence.icao24().hex().equalsIgnoreCase(icao24)) {
        throw new IdentityException(
            ApiErrorCode.HT_TRACK_CHANGED,
            "Track " + trackNumber + " is now a different aircraft. Refresh and try again.",
            null);
      }
      TrackIdentity next;
      try {
        next = decision.apply(aircraft);
      } catch (IllegalArgumentException ex) {
        throw new IdentityException(
            ApiErrorCode.HT_INVALID_IDENTITY_CHANGE, ex.getMessage(), ex);
      }
      try {
        store(List.of(change(aircraft, entryOf(aircraft), next)));
      } catch (RuntimeException ex) {
        throw new IdentityException(
            ApiErrorCode.HT_IDENTITY_LOG_UNAVAILABLE,
            "The change could not be recorded, so the identity was not changed",
            ex);
      }
      return next;
    } finally {
      changing.unlock();
    }
  }

  private void store(List<IdentityChange> changes) {
    identityLog.append(changes);
    for (IdentityChange change : changes) {
      entries.put(
          change.trackNumber(), new Entry(change.trackId(), change.icao24(), change.current()));
      if (change.current().operatorId() != null
          || change.current().identity() == Identity.SUSPECT) {
        log.info(
            "Track {} changed from {} to {}, set by {}",
            change.trackNumber(),
            change.previous(),
            change.current().identity(),
            change.current().setBy());
      }
    }
  }

  private Entry entryOf(Aircraft aircraft) {
    Entry entry = entries.get(aircraft.trackNumber);
    return entry != null && entry.icao24.equals(aircraft.evidence.icao24())
        ? entry
        : new Entry(
            UUID.randomUUID(), aircraft.evidence.icao24(), TrackIdentity.NOT_ASSESSED);
  }

  private static IdentityChange change(Aircraft aircraft, Entry before, TrackIdentity next) {
    return new IdentityChange(
        before.trackId,
        aircraft.trackNumber,
        aircraft.provenance,
        before.icao24,
        before.identity.identity(),
        next);
  }

  /** Brings the entries of all sources together: newest value wins, but any 7500 counts. */
  private Map<Integer, Aircraft> currentAircraft() {
    Map<Integer, List<TrackState>> states = new HashMap<>();
    for (TrackedAircraft tracked : trackStore.findAll(ReleaseLabel.RESTRICTED)) {
      states
          .computeIfAbsent(tracked.systemTrackNumber(), number -> new ArrayList<>())
          .add(tracked.trackState());
    }
    Map<Integer, Aircraft> aircraft = new HashMap<>();
    states.forEach(
        (number, sources) -> {
          sources.sort(Comparator.comparing(TrackState::lastPositionTime).reversed());
          TrackState newest = sources.getFirst();
          Squawk squawk =
              sources.stream()
                  .map(TrackState::lastKnownSquawk)
                  .filter(Objects::nonNull)
                  .reduce((first, other) -> !first.isHijack() && other.isHijack() ? other : first)
                  .orElse(null);
          aircraft.put(
              number,
              new Aircraft(
                  number,
                  newest.source().provenance(),
                  new Evidence(
                      newest.icao24(),
                      sources.stream()
                          .map(TrackState::lastKnownCallsign)
                          .filter(Objects::nonNull)
                          .findFirst()
                          .orElse(null),
                      squawk)));
        });
    return aircraft;
  }

  /** PostgreSQL keeps microseconds; the same precision here makes both copies equal. */
  private Instant now() {
    return clock.instant().truncatedTo(ChronoUnit.MICROS);
  }

  private static IdentityException notFound(int trackNumber) {
    return new IdentityException(
        ApiErrorCode.HT_TRACK_NOT_FOUND, "There is no active track " + trackNumber, null);
  }
}
