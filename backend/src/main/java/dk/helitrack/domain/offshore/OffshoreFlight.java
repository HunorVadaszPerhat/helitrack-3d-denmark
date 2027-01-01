package dk.helitrack.domain.offshore;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * An offshore flight from its plan to its arrival message (Sub-Task 3.5.1).
 *
 * <p>Every change makes a new version, and the old ones stay on record. An active flight without
 * endurance or number on board cannot be made: this constructor is the only way to one.
 *
 * @param version 1 for the first plan, then one more with every change
 * @param departedAt the actual take-off; null while planned
 * @param closedAt arrival or cancellation; null while the flight is open
 * @param changedBy who made this version, as typed; not proof before sign-in exists (Feature 3.6)
 */
public record OffshoreFlight(
    UUID id,
    int version,
    Status status,
    FlightPlan plan,
    Instant departedAt,
    Instant closedAt,
    String changedBy,
    Instant changedAt) {

  public enum Status {
    PLANNED,
    /** From the take-off until the arrival message ({@code HT-OFF-01}). */
    ACTIVE,
    ARRIVED,
    CANCELLED;

    public boolean isOpen() {
      return this == PLANNED || this == ACTIVE;
    }

    boolean hasFlown() {
      return this == ACTIVE || this == ARRIVED;
    }
  }

  static final int MAX_OPERATOR_LENGTH = 64;

  /** A plan for a later or an earlier day is more likely a wrong date. */
  static final Duration PLAN_AHEAD = Duration.ofDays(7);
  static final Duration PLAN_BEHIND = Duration.ofDays(1);

  /** Who leaves earlier than this has to change the plan first. */
  static final Duration EARLY_DEPARTURE = Duration.ofHours(1);

  /** A clock in the browser may be a little ahead. */
  static final Duration CLOCK_TOLERANCE = Duration.ofMinutes(1);

  public OffshoreFlight {
    changedBy = changedBy == null ? "" : changedBy.strip();
    FlightPlan.check(
        !changedBy.isEmpty() && changedBy.length() <= MAX_OPERATOR_LENGTH,
        "The operator is missing or longer than " + MAX_OPERATOR_LENGTH + " characters");
    FlightPlan.check(plan != null, "The plan is missing");
    if (id == null || changedAt == null || version < 1) {
      throw new IllegalArgumentException("id, version and changedAt are required");
    }
    if (status.hasFlown() != (departedAt != null) || status.isOpen() != (closedAt == null)) {
      throw new IllegalArgumentException("The times do not fit the status " + status);
    }
    if (status.hasFlown() && !plan.missing().isEmpty()) {
      throw new IllegalStateException(
          plan.callsign().value()
              + " cannot depart without "
              + plan.missing().stream()
                  .map(FlightPlan.Required::text)
                  .collect(Collectors.joining(" and ")));
    }
  }

  public static OffshoreFlight file(FlightPlan plan, String operator, Instant now) {
    checkDate(plan, now);
    return new OffshoreFlight(
        UUID.randomUUID(), 1, Status.PLANNED, plan, null, null, operator, now);
  }

  /** While the flight is active, this is for a new ETA, new fuel, or people who got off or on. */
  public OffshoreFlight revise(FlightPlan changed, String operator, Instant now) {
    FlightPlan.check(changed != null, "The plan is missing");
    if (!status.isOpen()) {
      throw new IllegalStateException(name() + " is closed and cannot be changed");
    }
    if (status == Status.PLANNED) {
      checkDate(changed, now);
    } else {
      FlightPlan.check(
          changed.callsign().equals(plan.callsign())
              && changed.provenance() == plan.provenance()
              && changed.departure().equals(plan.departure())
              && changed.plannedDeparture().equals(plan.plannedDeparture()),
          "Callsign, source and departure cannot change after the take-off");
    }
    return next(status, changed, departedAt, null, operator, now);
  }

  /** The flight goes active. Needs endurance and number on board. */
  public OffshoreFlight depart(Instant takeOff, String operator, Instant now) {
    expect(Status.PLANNED, "depart");
    FlightPlan.check(takeOff != null, "The take-off time is missing");
    checkPast(takeOff, now);
    FlightPlan.check(
        !takeOff.isBefore(plan.plannedDeparture().minus(EARLY_DEPARTURE)),
        "The take-off is more than an hour before the planned departure. Check the time, or change"
            + " the plan first");
    return next(Status.ACTIVE, plan, takeOff, null, operator, now);
  }

  /** The arrival message at the destination. Nothing else ends an active flight. */
  public OffshoreFlight arrive(Instant arrival, String operator, Instant now) {
    expect(Status.ACTIVE, "arrive");
    FlightPlan.check(arrival != null, "The arrival time is missing");
    checkPast(arrival, now);
    FlightPlan.check(!arrival.isBefore(departedAt), "The arrival is before the take-off");
    return next(Status.ARRIVED, plan, departedAt, arrival, operator, now);
  }

  public OffshoreFlight cancel(String operator, Instant now) {
    expect(Status.PLANNED, "be cancelled");
    return next(Status.CANCELLED, plan, null, now, operator, now);
  }

  /** The actual take-off, or the planned one before that. */
  public Instant departure() {
    return departedAt != null ? departedAt : plan.plannedDeparture();
  }

  public Instant eta(RouteStop stop) {
    return departure().plus(Duration.ofMinutes(stop.minutesFromDeparture()));
  }

  /** When the fuel runs out, or null if the endurance is unknown. */
  public Instant fuelUntil() {
    return plan.enduranceMinutes() == null
        ? null
        : departure().plus(Duration.ofMinutes(plan.enduranceMinutes()));
  }

  private OffshoreFlight next(
      Status next, FlightPlan newPlan, Instant departed, Instant closed, String by, Instant now) {
    return new OffshoreFlight(id, version + 1, next, newPlan, departed, closed, by, now);
  }

  private String name() {
    return plan.callsign().value();
  }

  private void expect(Status required, String step) {
    if (status != required) {
      throw new IllegalStateException(name() + " is " + status + " and cannot " + step);
    }
  }

  private static void checkDate(FlightPlan plan, Instant now) {
    FlightPlan.check(plan != null, "The plan is missing");
    FlightPlan.check(
        plan.plannedDeparture().isAfter(now.minus(PLAN_BEHIND))
            && plan.plannedDeparture().isBefore(now.plus(PLAN_AHEAD)),
        "The planned departure is not within the last day or the next 7 days. Check the date");
  }

  private static void checkPast(Instant time, Instant now) {
    FlightPlan.check(
        !time.isAfter(now.plus(CLOCK_TOLERANCE)), "The time is in the future. Times are in UTC");
  }
}
