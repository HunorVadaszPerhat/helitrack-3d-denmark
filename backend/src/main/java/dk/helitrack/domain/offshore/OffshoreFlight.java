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
 * @param progress how far it has come; null until it has departed (Sub-Task 3.5.2)
 * @param report what this version records, or null if it is not a report from the crew
 * @param changedBy who made this version: the user name from the access token (Sub-Task 3.6.1), typed before
 */
public record OffshoreFlight(
    UUID id,
    int version,
    Status status,
    FlightPlan plan,
    Instant departedAt,
    Instant closedAt,
    Progress progress,
    FlightReport.Kind report,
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

  public static final int MAX_OPERATOR_LENGTH = 64;

  /** A plan for a later or an earlier day is more likely a wrong date. */
  static final Duration PLAN_AHEAD = Duration.ofDays(7);
  static final Duration PLAN_BEHIND = Duration.ofDays(1);

  /** Who leaves earlier than this has to change the plan first. */
  static final Duration EARLY_DEPARTURE = Duration.ofHours(1);

  /** A clock in the browser may be a little ahead. */
  static final Duration CLOCK_TOLERANCE = Duration.ofMinutes(1);

  /** A new estimate that is this much later is more likely a wrong hour or day. */
  static final Duration LONGEST_NEW_DELAY = Duration.ofHours(1);

  public OffshoreFlight {
    changedBy = changedBy == null ? "" : changedBy.strip();
    FlightPlan.check(
        !changedBy.isEmpty() && changedBy.length() <= MAX_OPERATOR_LENGTH,
        "The operator is missing or longer than " + MAX_OPERATOR_LENGTH + " characters");
    FlightPlan.check(plan != null, "The plan is missing");
    if (id == null || changedAt == null || version < 1) {
      throw new IllegalArgumentException("id, version and changedAt are required");
    }
    if (status.hasFlown() != (departedAt != null)
        || status.hasFlown() != (progress != null)
        || status.isOpen() != (closedAt == null)) {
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
        UUID.randomUUID(), 1, Status.PLANNED, plan, null, null, null, null, operator, now);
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
      int reached = progress.reached();
      FlightPlan.check(
          changed.stops().size() > reached
              && changed.stops().subList(0, reached).equals(plan.stops().subList(0, reached)),
          "Stops that were reached already cannot change");
    }
    return next(status, changed, departedAt, null, progress, null, operator, now);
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
    return next(
        Status.ACTIVE, plan, takeOff, null, Progress.start(takeOff), null, operator, now);
  }

  /** What the crew has reported. Every report moves the time of the next one (Sub-Task 3.5.2). */
  public OffshoreFlight report(FlightReport report, String operator, Instant now) {
    expect(Status.ACTIVE, "report");
    FlightPlan.check(report != null, "The report is missing");
    checkPast(report.at(), now);
    FlightPlan.check(
        !report.at().isBefore(progress.lastReportAt()),
        "The report is older than the last one. Check the time");
    boolean takeOff = report.kind() == FlightReport.Kind.TAKE_OFF;
    if (takeOff && !progress.onDeck()) {
      throw new IllegalStateException(name() + " is in the air already");
    }
    if (progress.onDeck() && !report.kind().fitsOnDeck()) {
      throw new IllegalStateException(
          name() + " is on " + place(progress.reached()).name() + ". Report the take-off first");
    }
    Progress heard =
        switch (report.kind()) {
          case POSITION, LANDING -> reach(report);
          case TAKE_OFF -> progress.tookOff(report.at());
          case OPERATIONS_NORMAL, CONFIRMED_SAFE -> progress.heardAt(report.at());
          case RADAR_SERVICE_ON -> progress.heardAt(report.at()).withRadarService(true);
          case RADAR_SERVICE_OFF -> progress.heardAt(report.at()).withRadarService(false);
          case NO_CONTACT -> progress.notReached(report.at());
        };
    return next(
        status,
        plan,
        departedAt,
        null,
        report.kind() == FlightReport.Kind.NO_CONTACT ? heard : withEstimate(heard, report),
        report.kind(),
        operator,
        now);
  }

  private Progress reach(FlightReport report) {
    int stop = report.stop();
    boolean landing = report.kind() == FlightReport.Kind.LANDING;
    FlightPlan.check(stop >= 1 && stop <= plan.stops().size(), "The route has no stop " + stop);
    String place = place(stop).name();
    FlightPlan.check(stop > progress.reached(), place + " was reached already, or left out");
    FlightPlan.check(
        stop < plan.stops().size(),
        place + " is the destination. Record the arrival, which ends the flight");
    FlightPlan.check(
        landing == place(stop).kind().isLanding(),
        place + (landing ? " is a reporting point without a landing" : " needs a landing"));
    Duration delay = Duration.between(planned(stop), report.at());
    return progress.reached(stop, report.at(), landing, delay);
  }

  /** Without a new estimate, the present delay stays. But the next place must not be in the past. */
  private Progress withEstimate(Progress heard, FlightReport report) {
    int next = heard.reached() + 1;
    String place = place(next).name();
    Instant estimate = report.nextEstimate();
    if (estimate == null) {
      FlightPlan.check(
          report.kind() != FlightReport.Kind.TAKE_OFF,
          "Enter when the crew expects to be at " + place);
      FlightPlan.check(
          heard.radarService() || planned(next).plus(heard.delay()).isAfter(report.at()),
          "The estimate for "
              + place
              + " has passed. Report "
              + place
              + " first, or enter the new estimate");
      return heard;
    }
    double miles =
        FlightPlan.nauticalMiles(place(heard.reached()).position(), place(next).position());
    Duration leg = Duration.between(heard.legStart(), estimate);
    FlightPlan.check(
        miles <= FlightPlan.MAX_KNOTS * leg.toSeconds() / 3_600,
        "%s is %.0f NM from %s, but estimated only %d min later. Check the estimate"
            .formatted(place, miles, place(heard.reached()).name(), leg.toMinutes()));
    Instant before = planned(next).plus(heard.delay());
    Instant latest = before.isAfter(report.at()) ? before : report.at();
    if (report.kind() == FlightReport.Kind.TAKE_OFF) {
      // The time on deck does not count. What was planned for both is enough for the flight.
      int minutes = minutes(next) - minutes(heard.reached());
      latest = report.at().plus(Duration.ofMinutes(minutes));
    }
    FlightPlan.check(
        !estimate.isAfter(latest.plus(LONGEST_NEW_DELAY)),
        "The estimate for "
            + place
            + " is more than an hour later than expected. Check the time, or change the plan");
    return heard.withDelay(Duration.between(planned(next), estimate));
  }

  /** The arrival message at the destination. Nothing else ends an active flight. */
  public OffshoreFlight arrive(Instant arrival, String operator, Instant now) {
    expect(Status.ACTIVE, "arrive");
    FlightPlan.check(arrival != null, "The arrival time is missing");
    checkPast(arrival, now);
    FlightPlan.check(!arrival.isBefore(departedAt), "The arrival is before the take-off");
    FlightPlan.check(
        !arrival.isBefore(progress.lastReportAt()), "The arrival is before the last report");
    return next(
        Status.ARRIVED, plan, departedAt, arrival, progress, null, operator, now);
  }

  public OffshoreFlight cancel(String operator, Instant now) {
    expect(Status.PLANNED, "be cancelled");
    return next(Status.CANCELLED, plan, null, now, null, null, operator, now);
  }

  /** The actual take-off, or the planned one before that. */
  public Instant departure() {
    return departedAt != null ? departedAt : plan.plannedDeparture();
  }

  /**
   * When the aircraft was at this stop, or when it is expected there by the last report.
   *
   * @param stop from 1
   */
  public Instant eta(int stop) {
    if (progress == null) {
      return planned(stop);
    }
    Instant reached = progress.reachedAt().get(stop);
    return reached != null ? reached : planned(stop).plus(progress.delay());
  }

  /** A stop of the route, or the departure as number 0. */
  public Place place(int stop) {
    return stop == 0 ? plan.departure() : plan.stops().get(stop - 1).place();
  }

  /** Number of the stop where the aircraft last took off, 0 for the departure. */
  int lastLanding() {
    int stop = progress == null ? 0 : progress.reached();
    while (stop > 0 && !(place(stop).kind().isLanding() && progress.reachedAt().containsKey(stop))) {
      stop--;
    }
    return stop;
  }

  /** Number of the next stop with a landing. The destination always has one. */
  int nextLanding() {
    int stop = progress == null ? 1 : progress.reached() + 1;
    while (!place(stop).kind().isLanding()) {
      stop++;
    }
    return stop;
  }

  private Instant planned(int stop) {
    return departure().plus(Duration.ofMinutes(minutes(stop)));
  }

  private int minutes(int stop) {
    return stop == 0 ? 0 : plan.stops().get(stop - 1).minutesFromDeparture();
  }

  /** When the fuel runs out, or null if the endurance is unknown. */
  public Instant fuelUntil() {
    return plan.enduranceMinutes() == null
        ? null
        : departure().plus(Duration.ofMinutes(plan.enduranceMinutes()));
  }

  private OffshoreFlight next(
      Status next,
      FlightPlan newPlan,
      Instant departed,
      Instant closed,
      Progress newProgress,
      FlightReport.Kind report,
      String by,
      Instant now) {
    return new OffshoreFlight(
        id, version + 1, next, newPlan, departed, closed, newProgress, report, by, now);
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
