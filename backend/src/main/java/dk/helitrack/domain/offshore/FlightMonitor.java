package dk.helitrack.domain.offshore;

import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.offshore.OffshoreFlight.Status;
import dk.helitrack.domain.prediction.Wgs84Ellipsoid;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Says when an active flight has to be heard next, and how it is doing (Sub-Task 3.5.2).
 *
 * <p>Everything follows from the recorded flight and the time, so a restart changes nothing ({@code
 * HT-OFF-02}).
 */
public final class FlightMonitor {

  /** What the operations room is waiting for. */
  public enum CallKind {
    POSITION,
    /** The arrival message after a landing, on the way or at the destination. */
    ARRIVAL,
    TAKE_OFF,
    OPERATIONS_NORMAL
  }

  /**
   * @param stop number of the stop that the call is about, from 1; for an operations-normal call and
   *     a take-off, the one the aircraft is flying to
   */
  public record ExpectedCall(CallKind kind, int stop, Instant at) {}

  /** The last position of the aircraft in the air picture. */
  public record Fix(
      Wgs84Position position, double groundSpeedMps, double trueTrackDegrees, Instant time) {}

  /**
   * When the aircraft will really be at the next stop, if it goes on like this.
   *
   * @param later than the crew has estimated; negative if earlier
   */
  public record TrackEstimate(Instant eta, Duration later, boolean newEstimateNeeded) {}

  public enum ReturnState {
    /** There is still time to decide. */
    POSSIBLE,
    /** The fuel reaches back from everywhere up to the next landing. */
    ALWAYS,
    /** The aircraft has to go on, or land somewhere else. */
    NO_LONGER
  }

  /**
   * Until when the aircraft can turn round and fly back to the place of its last take-off, and land
   * there with the final reserve.
   *
   * @param at null if {@link ReturnState#ALWAYS}, or if it was before the last report
   * @param nauticalMiles distance from that place along the route at this time; null like {@code at}
   */
  public record PointOfNoReturn(ReturnState state, Place returnTo, Instant at, Double nauticalMiles) {}

  /** Slower towards the next stop than this, an estimate says nothing. */
  static final double MIN_CLOSING_MPS = 15;

  private static final Duration LOOK = Duration.ofMinutes(1);
  private static final double SECONDS_PER_HOUR = 3_600;

  private final MonitoringRules rules;

  public FlightMonitor(MonitoringRules rules) {
    this.rules = Objects.requireNonNull(rules, "rules must not be null");
  }

  /** The next call, or empty if the flight is not active. An active flight always has one. */
  public Optional<ExpectedCall> nextCall(OffshoreFlight flight) {
    if (flight.status() != Status.ACTIVE) {
      return Optional.empty();
    }
    Progress progress = flight.progress();
    int next = progress.reached() + 1;
    Instant eta = flight.eta(next);
    if (progress.onDeck()) {
      // Nobody reports when it will take off. But it should be in the air before it arrives.
      return Optional.of(new ExpectedCall(CallKind.TAKE_OFF, next, eta));
    }
    if (progress.radarService()) {
      // Position reports are not required, the arrival message is.
      int landing = flight.nextLanding();
      return Optional.of(new ExpectedCall(CallKind.ARRIVAL, landing, flight.eta(landing)));
    }
    Instant operationsNormal = progress.lastReportAt().plus(rules.operationsNormalAfter());
    boolean longLeg = Duration.between(progress.legStart(), eta).compareTo(rules.longLeg()) > 0;
    if (longLeg && operationsNormal.isBefore(eta)) {
      return Optional.of(new ExpectedCall(CallKind.OPERATIONS_NORMAL, next, operationsNormal));
    }
    boolean landing = flight.place(next).kind().isLanding();
    return Optional.of(
        new ExpectedCall(landing ? CallKind.ARRIVAL : CallKind.POSITION, next, eta));
  }

  /**
   * Compares the estimate of the crew with the air picture. Empty if the aircraft is not flying
   * towards the next stop, or if nothing is there to compare.
   */
  public Optional<TrackEstimate> trackEstimate(OffshoreFlight flight, Fix fix) {
    if (flight.status() != Status.ACTIVE || flight.progress().onDeck()) {
      return Optional.empty();
    }
    int next = flight.progress().reached() + 1;
    Wgs84Position target = flight.place(next).position();
    double distance = metres(fix.position(), target);
    Wgs84Ellipsoid.DirectResult soon =
        Wgs84Ellipsoid.direct(
            fix.position().latitudeDegrees(),
            fix.position().longitudeDegrees(),
            fix.trueTrackDegrees(),
            // Not beyond the stop, or the last minute before it would look like flying away.
            Math.min(fix.groundSpeedMps() * LOOK.toSeconds(), distance));
    double seconds = Math.min(LOOK.toSeconds(), distance / fix.groundSpeedMps());
    double closing =
        (distance - metres(Wgs84Position.of(soon.latitudeDegrees(), soon.longitudeDegrees()), target))
            / seconds;
    if (!(closing >= MIN_CLOSING_MPS)) {
      return Optional.empty();
    }
    Instant eta = fix.time().plusSeconds(Math.round(distance / closing));
    Duration later = Duration.between(flight.eta(next), eta);
    return Optional.of(
        new TrackEstimate(eta, later, later.abs().compareTo(rules.estimateTolerance()) > 0));
  }

  /**
   * The classic formula, time = endurance x speed home / (speed out + speed home), but along the
   * route with its points.
   *
   * <p>The difference between airspeed and speed over the ground is the wind. A headwind on the way
   * home counts in full. A tailwind does not count: what looks like one may also be a slow aircraft.
   *
   * @return empty if the airspeed or the endurance is unknown, on deck, and after the flight
   */
  public Optional<PointOfNoReturn> pointOfNoReturn(OffshoreFlight flight, Instant now) {
    FlightPlan plan = flight.plan();
    Progress progress = flight.progress();
    if (!flight.status().isOpen()
        || plan.cruiseKnots() == null
        || plan.enduranceMinutes() == null
        || progress != null && progress.onDeck()) {
      return Optional.empty();
    }
    int reached = progress == null ? 0 : progress.reached();
    int from = flight.lastLanding();
    int to = flight.nextLanding();
    Instant takeOff = progress == null ? flight.departure() : progress.tookOffAt();
    double hours = seconds(takeOff, flight.eta(to)) / SECONDS_PER_HOUR;
    if (hours <= 0) {
      return Optional.empty();
    }
    double speedOut = miles(flight, from, to) / hours;
    double speedHome = Math.clamp(2 * plan.cruiseKnots() - speedOut, 1, plan.cruiseKnots());
    Instant back = flight.fuelUntil().minus(rules.finalReserve());
    Place home = flight.place(from);

    Instant time = progress == null ? takeOff : progress.legStart();
    double distance = miles(flight, from, reached);
    double spare = seconds(time, back) - distance / speedHome * SECONDS_PER_HOUR;
    if (spare < 0) {
      return Optional.of(new PointOfNoReturn(ReturnState.NO_LONGER, home, null, null));
    }
    for (int stop = reached + 1; stop <= to; stop++) {
      Instant eta = flight.eta(stop);
      double leg = miles(flight, stop - 1, stop);
      // What the leg costs: the time to fly it, and the time to fly it back.
      double legSeconds = Math.max(0, seconds(time, eta));
      double cost = legSeconds + leg / speedHome * SECONDS_PER_HOUR;
      if (cost > spare) {
        double part = spare / cost;
        Instant at = time.plusSeconds((long) (part * legSeconds));
        return Optional.of(
            new PointOfNoReturn(
                now.isBefore(at) ? ReturnState.POSSIBLE : ReturnState.NO_LONGER,
                home,
                at,
                distance + part * leg));
      }
      spare -= cost;
      distance += leg;
      time = eta;
    }
    return Optional.of(new PointOfNoReturn(ReturnState.ALWAYS, home, null, null));
  }

  private static double miles(OffshoreFlight flight, int from, int to) {
    double miles = 0;
    for (int stop = from + 1; stop <= to; stop++) {
      miles +=
          FlightPlan.nauticalMiles(
              flight.place(stop - 1).position(), flight.place(stop).position());
    }
    return miles;
  }

  private static double seconds(Instant from, Instant to) {
    return Duration.between(from, to).toMillis() / 1_000.0;
  }

  private static double metres(Wgs84Position from, Wgs84Position to) {
    return FlightPlan.metres(from, to);
  }
}
