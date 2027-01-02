package dk.helitrack.application.offshore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import dk.helitrack.application.traffic.ApiErrorCode;
import dk.helitrack.domain.model.Callsign;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.offshore.FlightMonitor;
import dk.helitrack.domain.offshore.FlightPlan;
import dk.helitrack.domain.offshore.FlightReport;
import dk.helitrack.domain.offshore.MonitoringRules;
import dk.helitrack.domain.offshore.OffshoreFlight;
import dk.helitrack.domain.offshore.OffshoreFlight.Status;
import dk.helitrack.domain.offshore.Place;
import dk.helitrack.domain.offshore.RouteStop;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class OffshoreFlightServiceTest {

  private static final Instant START = Instant.parse("2027-01-02T10:00:00Z");

  private static final FlightMonitor MONITOR = new FlightMonitor(MonitoringRules.DENMARK);

  private Instant now = START;
  private final Clock clock = mock(Clock.class);
  private final FakeOffshoreFlightLog log = new FakeOffshoreFlightLog();
  private final OffshoreFlightService service = new OffshoreFlightService(log, MONITOR, clock);

  OffshoreFlightServiceTest() {
    when(clock.instant()).thenAnswer(call -> now);
  }

  @Test
  @DisplayName("3.5.1: a refused departure leaves no trace, and the completed flight can go")
  void departure() {
    OffshoreFlight planned = service.file(plan("SIMSHU1", DataProvenance.SIMULATED, null), "op-7");
    assertRefused(
        ApiErrorCode.HT_FLIGHT_STEP_REFUSED,
        "SIMSHU1 cannot depart without the number of people on board",
        () -> service.depart(planned.id(), 1, now, "op-7"));
    assertThat(log.versions).containsExactly(planned);

    service.revise(planned.id(), 1, plan("SIMSHU1", DataProvenance.SIMULATED, 12), "op-7");
    OffshoreFlight active = service.depart(planned.id(), 2, now, "op-7");
    assertThat(active.status()).isEqualTo(Status.ACTIVE);
    assertThat(service.list()).containsExactly(active);
    assertThat(log.versions).hasSize(3);
  }

  @Test
  @DisplayName("Two operators: the second one sees what the first one did, and cannot undo it")
  void oldScreen() {
    UUID id = service.file(plan("SIMSHU1", DataProvenance.SIMULATED, 12), "op-7").id();
    service.revise(id, 1, plan("SIMSHU1", DataProvenance.SIMULATED, 14), "op-7");
    assertRefused(
        ApiErrorCode.HT_FLIGHT_CHANGED,
        "changed by somebody else",
        () -> service.depart(id, 1, now, "op-8"));
    assertThat(service.list())
        .singleElement()
        .satisfies(flight -> assertThat(flight.plan().peopleOnBoard()).isEqualTo(14));
  }

  @Test
  @DisplayName("Another backend on the same database was faster between reading and writing")
  void lostRace() {
    OffshoreFlightLog slow = mock(OffshoreFlightLog.class);
    OffshoreFlight planned =
        OffshoreFlight.file(plan("SIMSHU1", DataProvenance.SIMULATED, 12), "op-7", now);
    when(slow.findNewest(planned.id())).thenReturn(java.util.Optional.of(planned));
    assertRefused(
        ApiErrorCode.HT_FLIGHT_CHANGED,
        "changed by somebody else",
        () -> new OffshoreFlightService(slow, MONITOR, clock).cancel(planned.id(), 1, "op-7"));
  }

  @Test
  @DisplayName("One callsign, one active flight; a simulated one does not block a real one")
  void oneActiveFlightPerCallsign() {
    OffshoreFlight first = depart("SIMSHU1", DataProvenance.SIMULATED);
    OffshoreFlight second =
        service.file(plan("SIMSHU1", DataProvenance.SIMULATED, 12), "op-7");
    assertRefused(
        ApiErrorCode.HT_FLIGHT_STEP_REFUSED,
        "Enter its arrival first",
        () -> service.depart(second.id(), 1, now, "op-7"));
    depart("SIMSHU1", DataProvenance.LIVE);
    service.arrive(first.id(), first.version(), now, "op-7");
    service.depart(second.id(), 1, now, "op-7");
  }

  @Test
  @DisplayName("Active first, then planned, then closed ones for 24 hours; open ones never vanish")
  void order() {
    OffshoreFlight closed = service.file(plan("CLOSED", DataProvenance.LIVE, 2), "op-7");
    service.file(plan("PLANNED", DataProvenance.LIVE, 2), "op-7");
    depart("ACTIVE", DataProvenance.LIVE);
    service.cancel(closed.id(), 1, "op-7");
    assertThat(callsigns()).containsExactly("ACTIVE", "PLANNED", "CLOSED");
    now = START.plus(Duration.ofDays(30));
    assertThat(callsigns()).containsExactly("ACTIVE", "PLANNED");
  }

  @Test
  @DisplayName("If the database is down, nothing happens, and the operator is told")
  void databaseDown() {
    OffshoreFlight planned = service.file(plan("SIMSHU1", DataProvenance.SIMULATED, 12), "op-7");
    log.down = true;
    assertRefused(
        ApiErrorCode.HT_FLIGHT_LOG_UNAVAILABLE,
        "could not be recorded",
        () -> service.file(plan("SIMSHU2", DataProvenance.SIMULATED, 12), "op-7"));
    assertRefused(
        ApiErrorCode.HT_FLIGHT_LOG_UNAVAILABLE,
        "cannot be read",
        () -> service.depart(planned.id(), 1, now, "op-7"));
    assertRefused(ApiErrorCode.HT_FLIGHT_LOG_UNAVAILABLE, "cannot be read", service::list);
    log.down = false;
    assertThat(service.list()).containsExactly(planned);
  }

  @Test
  @DisplayName("3.5.3: a later ETA or more fuel must not put off the alarm for a missing aircraft")
  void planCannotHideMissingAircraft() {
    OffshoreFlight flight = depart("SIMSHU1", DataProvenance.SIMULATED);
    FlightPlan moreFuel = plan("SIMSHU1", DataProvenance.SIMULATED, 12, 64, 300);
    FlightPlan laterEta = plan("SIMSHU1", DataProvenance.SIMULATED, 12, 90, 200);

    // Heard in time: both are ordinary changes.
    flight = service.revise(flight.id(), flight.version(), moreFuel, "op-7");
    flight = service.revise(flight.id(), flight.version(), laterEta, "op-7");

    // Nobody answers, although no call is overdue yet.
    now = START.plus(Duration.ofMinutes(5));
    flight = report(flight, FlightReport.Kind.NO_CONTACT, null);
    assertHides(flight, moreFuel);
    flight = report(flight, FlightReport.Kind.CONFIRMED_SAFE, null);
    flight = service.revise(flight.id(), flight.version(), moreFuel, "op-7");

    // The call at minute 20 is missing. People and less fuel can still be corrected.
    now = START.plus(Duration.ofMinutes(21));
    assertHides(flight, plan("SIMSHU1", DataProvenance.SIMULATED, 12, 64, 301));
    FlightPlan corrected = plan("SIMSHU1", DataProvenance.SIMULATED, 11, 64, 200);
    flight = service.revise(flight.id(), flight.version(), corrected, "op-7");

    // The fuel has ended. After a report since then, the endurance was simply wrong.
    flight = report(flight, FlightReport.Kind.OPERATIONS_NORMAL, 80);
    now = START.plus(Duration.ofMinutes(201));
    assertHides(flight, moreFuel);
    flight = report(flight, FlightReport.Kind.CONFIRMED_SAFE, 230);
    service.revise(flight.id(), flight.version(), moreFuel, "op-7");
  }

  private OffshoreFlight report(OffshoreFlight flight, FlightReport.Kind kind, Integer estimate) {
    Instant next = estimate == null ? null : START.plus(Duration.ofMinutes(estimate));
    return service.report(
        flight.id(), flight.version(), new FlightReport(kind, now, null, next), "op-7");
  }

  private void assertHides(OffshoreFlight flight, FlightPlan plan) {
    assertRefused(
        ApiErrorCode.HT_FLIGHT_STEP_REFUSED,
        "would put off the alarm",
        () -> service.revise(flight.id(), flight.version(), plan, "op-7"));
  }

  @Test
  void unknownFlightAndWrongInput() {
    assertRefused(
        ApiErrorCode.HT_FLIGHT_NOT_FOUND,
        "no such flight",
        () -> service.cancel(UUID.randomUUID(), 1, "op-7"));
    assertRefused(
        ApiErrorCode.HT_INVALID_FLIGHT_PLAN,
        "operator",
        () -> service.file(plan("SIMSHU1", DataProvenance.SIMULATED, 12), " "));
  }

  private List<String> callsigns() {
    return service.list().stream().map(flight -> flight.plan().callsign().value()).toList();
  }

  private OffshoreFlight depart(String callsign, DataProvenance provenance) {
    OffshoreFlight planned = service.file(plan(callsign, provenance, 12), "op-7");
    return service.depart(planned.id(), 1, now, "op-7");
  }

  private static void assertRefused(ApiErrorCode code, String message, ThrowingCallable step) {
    assertThatThrownBy(step)
        .isInstanceOfSatisfying(
            OffshoreFlightException.class, ex -> assertThat(ex.errorCode()).isEqualTo(code))
        .hasMessageContaining(message);
  }

  private static FlightPlan plan(String callsign, DataProvenance provenance, Integer people) {
    return plan(callsign, provenance, people, 64, 200);
  }

  private static FlightPlan plan(
      String callsign, DataProvenance provenance, Integer people, int minutes, int endurance) {
    return new FlightPlan(
        Callsign.of(callsign),
        provenance,
        START,
        new Place(Place.Kind.AERODROME, "EKEB", Wgs84Position.of(55.5259, 8.5534)),
        List.of(
            new RouteStop(
                new Place(Place.Kind.HELIDECK, "Deck-A", Wgs84Position.of(55.7, 4.8)), minutes)),
        endurance,
        people,
        null);
  }
}
