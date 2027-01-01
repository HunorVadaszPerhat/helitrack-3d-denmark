package dk.helitrack.domain.airpicture;

import dk.helitrack.domain.airpicture.TrackIdentity.SetBy;
import dk.helitrack.domain.model.Callsign;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.Squawk;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;

/**
 * Proposes an identity from what an aircraft transmits (Sub-Task 3.3.3). The first rule that applies
 * wins, most serious first.
 *
 * <p>Everything here can be faked: an aircraft chooses its own address, callsign and squawk. Real
 * identification needs encrypted answers (Mode 5) or a flight plan, which this project does not
 * have. So these rules sort traffic for the operator; they prove nothing.
 */
public final class IdentityRules {

  private final Set<Icao24> friendlyAddresses;

  public IdentityRules(Set<Icao24> friendlyAddresses) {
    this.friendlyAddresses = Set.copyOf(friendlyAddresses);
  }

  /**
   * What the sensors say about one aircraft.
   *
   * @param callsign null if none was received
   * @param squawk null if none was received
   */
  public record Evidence(Icao24 icao24, Callsign callsign, Squawk squawk) {}

  /** Returns the new identity, or empty if the current one stays. */
  public Optional<TrackIdentity> update(TrackIdentity current, Evidence evidence, Instant now) {
    if (!current.mayBeReplacedByRule()) {
      return Optional.empty();
    }
    TrackIdentity proposed = assess(evidence, now);
    boolean firstTime = current.since() == null;
    return firstTime || proposed.identity() != current.identity()
        ? Optional.of(proposed)
        : Optional.empty();
  }

  /** Applies the rules without looking at the current identity. */
  public TrackIdentity assess(Evidence evidence, Instant now) {
    if (evidence.squawk() != null && evidence.squawk().isHijack()) {
      return byRule(Identity.SUSPECT, "Squawk 7500 (unlawful interference)", now);
    }
    if (friendlyAddresses.contains(evidence.icao24())) {
      return byRule(Identity.FRIEND, "Address is on the list of own aircraft", now);
    }
    if (evidence.callsign() != null) {
      return byRule(Identity.NEUTRAL, "Identifies itself with address and callsign", now);
    }
    return byRule(Identity.UNKNOWN, "No callsign received", now);
  }

  private static TrackIdentity byRule(Identity identity, String reason, Instant now) {
    return new TrackIdentity(identity, SetBy.RULE, reason, null, now);
  }
}
