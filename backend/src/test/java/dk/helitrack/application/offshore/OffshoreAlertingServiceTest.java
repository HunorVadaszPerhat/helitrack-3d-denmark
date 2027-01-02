package dk.helitrack.application.offshore;

import static dk.helitrack.domain.offshore.AlertingPhase.ALERT;
import static dk.helitrack.domain.offshore.AlertingPhase.DISTRESS;
import static dk.helitrack.domain.offshore.AlertingPhase.UNCERTAINTY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import dk.helitrack.application.alert.AlertLifecycleService;
import dk.helitrack.application.offshore.OffshoreAlertingService.FlightInPhase;
import dk.helitrack.domain.alert.AlertCategory;
import dk.helitrack.domain.alert.AlertSeverity;
import dk.helitrack.domain.alert.AlertState;
import dk.helitrack.domain.alert.OperationalAlert;
import dk.helitrack.domain.model.Callsign;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.offshore.AlertingPhase;
import dk.helitrack.domain.offshore.AlertingRules;
import dk.helitrack.domain.offshore.AlertingRules.Cause;
import dk.helitrack.domain.offshore.AlertingRules.PhaseTimes;
import dk.helitrack.domain.offshore.FlightMonitor;
import dk.helitrack.domain.offshore.FlightPlan;
import dk.helitrack.domain.offshore.FlightReport;
import dk.helitrack.domain.offshore.FlightReport.Kind;
import dk.helitrack.domain.offshore.MonitoringRules;
import dk.helitrack.domain.offshore.OffshoreFlight;
import dk.helitrack.domain.offshore.Place;
import dk.helitrack.domain.offshore.RouteStop;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Alerting phases with a fake clock (Sub-Task 3.5.3, {@code HT-OFF-02}). */
class OffshoreAlertingServiceTest {

  private static final Instant OFF = Instant.parse("2027-01-02T10:00:00Z");

  private Instant now = OFF;
  private final Clock clock = mock(Clock.class);
  private final FakeOffshoreFlightLog log = new FakeOffshoreFlightLog();
  private final AlertLifecycleService alerts = new AlertLifecycleService();
  private final FlightMonitor monitor = new FlightMonitor(MonitoringRules.DENMARK);
  private OffshoreAlertingService service = newService(alerts);

  OffshoreAlertingServiceTest() {
    when(clock.instant()).thenAnswer(call -> now);
  }

  @Test
  @DisplayName("3.5.3: en route, 3 min after the missed call the alert, 10 min after it distress")
  void enRoute() {
    active("SIMSHU1", 200, point(20), deck(45)); // Position expected at minute 20
    assertPhase("20:00", null);
    assertPhase("22:59", null);
    assertPhase("23:00", ALERT);
    assertPhase("29:59", ALERT);
    assertPhase("30:00", DISTRESS);
    assertThat(recorded())
        .containsExactly(
            "UNCERTAINTY 23:00 MISSED_CALL", "ALERT 23:00 MISSED_CALL", "DISTRESS 30:00 MISSED_CALL");
  }

  @Test
  @DisplayName("Uncertainty and alert start together, so the operator is told about the alert")
  void nextPhase() {
    OffshoreFlight flight = active("SIMSHU1", 200, point(20), deck(45));
    AlertingRules.Assessment assessment =
        AlertingRules.DENMARK.assess(flight, monitor.nextCall(flight).orElseThrow(), OFF);
    assertThat(assessment.current()).isNull();
    assertThat(assessment.next().phase()).isEqualTo(ALERT);
    assertThat(assessment.next().since()).isEqualTo(OFF.plusSeconds(23 * 60));
  }

  @Test
  @DisplayName("3.5.3: a missed operations-normal call counts like a missed position")
  void operationsNormal() {
    active("SIMSHU1", 200, deck(64)); // Expected at minute 15
    assertPhase("17:59", null);
    assertPhase("18:00", ALERT);
    assertPhase("25:00", DISTRESS);
  }

  @Test
  @DisplayName("3.5.3: helideck, 5 min after the ETA the alert, 10 min after it distress")
  void helideck() {
    active("SIMSHU1", 200, deck(18)); // Arrival message expected at minute 18
    assertPhase("22:59", null);
    assertPhase("23:00", ALERT);
    assertPhase("27:59", ALERT);
    assertPhase("28:00", DISTRESS);
  }

  @Test
  @DisplayName("HT-OFF-02: the phase starts on time without the database, and is recorded later")
  void databaseDown() {
    active("SIMSHU1", 200, point(20), deck(45));
    at("10:00");
    log.down = true;
    assertPhase("23:00", ALERT);
    assertThat(service.status().flightsCurrent()).isFalse();
    assertThat(log.phases).isEmpty();
    log.down = false;
    at("26:00");
    assertThat(service.status().flightsCurrent()).isTrue();
    assertThat(recorded())
        .containsExactly("UNCERTAINTY 23:00 MISSED_CALL", "ALERT 23:00 MISSED_CALL");
    assertThat(log.phases).allMatch(phase -> phase.noticedAt().equals(OFF.plusSeconds(23 * 60)));
  }

  @Test
  @DisplayName("HT-OFF-02: after a restart each phase has the same start, and is recorded once")
  void restart() {
    active("SIMSHU1", 200, point(20), deck(45));
    assertPhase("24:00", ALERT);

    service = newService(new AlertLifecycleService());
    assertThat(service.status().evaluatedAt()).isNull();
    assertPhase("24:30", ALERT);
    assertThat(log.phases).hasSize(2);

    // Down when distress should have begun
    service = newService(new AlertLifecycleService());
    assertPhase("41:00", DISTRESS);
    assertThat(recorded()).endsWith("DISTRESS 30:00 MISSED_CALL").hasSize(3);
    assertThat(log.phases.getLast().noticedAt()).isEqualTo(OFF.plusSeconds(41 * 60));
  }

  @Test
  @DisplayName("An unanswered call starts the uncertainty phase at once, and any sign of life ends it")
  void noContact() {
    OffshoreFlight flight = active("SIMSHU1", 200, point(20), deck(45));
    flight = report(flight, Kind.NO_CONTACT, 12, null);
    assertPhase("12:00", UNCERTAINTY);
    flight = report(flight, Kind.NO_CONTACT, 14, null); // The first attempt counts
    assertPhase("14:00", UNCERTAINTY);
    assertThat(recorded()).containsExactly("UNCERTAINTY 12:00 NO_CONTACT");
    assertThat(service.status().inPhase().getFirst().assessment().next().phase()).isEqualTo(ALERT);
    assertPhase("23:00", ALERT); // Attempts do not put it off
    flight = report(flight, Kind.CONFIRMED_SAFE, 24, 28);
    assertPhase("24:00", null);
    assertPhase("30:59", null);
    assertPhase("31:00", ALERT);
    assertThat(flight.progress().noContactSince()).isNull();
  }

  @Test
  @DisplayName("Fuel used up: distress, even if no call is overdue")
  void fuel() {
    OffshoreFlight flight = active("SIMSHU1", 30, deck(25), deck(60));
    flight = report(flight, Kind.OPERATIONS_NORMAL, 15, 35);
    assertPhase("29:59", null);
    assertPhase("30:00", DISTRESS);
    assertThat(recorded()).containsExactly("DISTRESS 30:00 FUEL");
    assertThat(alerts.listOpen().getFirst().reason()).contains("fuel lasted until");

    // On a helideck nobody falls out of the sky.
    report(flight, Kind.LANDING, 31, null);
    assertPhase("31:00", null);
  }

  @Test
  @DisplayName("Each phase is an alert of its own, to be acknowledged again, and ends by itself")
  void alertForEachPhase() {
    OffshoreFlight flight = active("SIMSHU1", 200, point(20), deck(45));
    report(flight, Kind.NO_CONTACT, 12, null);
    at("12:00");
    assertOpen(AlertSeverity.CAUTION, AlertState.RAISED);
    at("23:00");
    assertOpen(AlertSeverity.CRITICAL, AlertState.RAISED);
    String id = service.status().inPhase().getFirst().alertId();
    alerts.acknowledge(id, "op-7", now);
    at("24:00");
    assertOpen(AlertSeverity.CRITICAL, AlertState.ACKNOWLEDGED);
    assertThat(service.status().inPhase().getFirst().acknowledged()).isTrue();

    // Closed by hand while the aircraft is still missing: it comes back.
    alerts.clear(id, now);
    at("24:01");
    assertOpen(AlertSeverity.CRITICAL, AlertState.RAISED);

    at("30:00");
    assertOpen(AlertSeverity.CRITICAL, AlertState.RAISED);
    assertThat(alerts.listOpen().getFirst().causingValues())
        .containsEntry("phase", "DETRESFA")
        .containsEntry("peopleOnBoard", "12")
        .containsEntry("provenance", "SIMULATED");

    log.append(log.versions.getLast().arrive(now, "op-7", now));
    at("30:05");
    assertThat(alerts.listOpen()).isEmpty();
    assertThat(service.status().activeFlights()).isZero();
  }

  @Test
  @DisplayName("3.5.6: every acknowledgement is recorded once, also if it was the last moment")
  void acknowledgements() {
    OffshoreFlight flight = active("SIMSHU1", 200, point(20), deck(45));
    at("23:00");
    alerts.acknowledge(alertId(), "op\n7", now);
    log.down = true;
    at("23:01");
    at("23:02");
    assertThat(log.acknowledged).isEmpty();
    log.down = false;
    at("23:03");
    PhaseAcknowledged first =
        new PhaseAcknowledged(
            flight.id(), ALERT, OFF.plusSeconds(23 * 60), "op 7", OFF.plusSeconds(23 * 60));
    assertThat(log.acknowledged).containsExactly(first);

    // Closed by hand, so it comes back and is acknowledged a second time.
    alerts.clear(alertId(), now);
    at("24:00");
    alerts.acknowledge(alertId(), "x".repeat(100), now);
    at("24:01");
    at("24:02");
    assertThat(log.acknowledged).hasSize(2);
    assertThat(log.acknowledged.getLast().by()).hasSize(64);

    // Distress begins, and is acknowledged right before the aircraft arrives.
    at("30:00");
    alerts.acknowledge(alertId(), "op-8", now);
    log.append(log.versions.getLast().arrive(now, "op-7", now));
    at("30:01");
    assertThat(log.acknowledged).hasSize(3);
    assertThat(log.acknowledged.getLast().phase()).isEqualTo(DISTRESS);
  }

  private String alertId() {
    return service.status().inPhase().getFirst().alertId();
  }

  @Test
  @DisplayName("The most serious flight comes first, then the one that is missing the longest")
  void order() {
    active("LATER", 200, point(19), deck(45));
    active("FIRST", 200, point(18), deck(45));
    active("FUEL", 22, deck(21));
    active("FINE", 200, point(20), deck(45));
    at("22:30");
    assertThat(service.status().inPhase())
        .extracting(each -> each.flight().plan().callsign().value())
        .containsExactly("FUEL", "FIRST", "LATER");
    assertThat(service.status().activeFlights()).isEqualTo(4);
  }

  @Test
  @DisplayName("The times are settings, and a wrong order stops the start of the service")
  void settings() {
    Duration one = Duration.ofMinutes(1);
    Duration two = Duration.ofMinutes(2);
    PhaseTimes short1 = new PhaseTimes(one, two, two.plus(one));
    service =
        new OffshoreAlertingService(
            log, monitor, new AlertingRules(short1, short1), alerts, clock);
    active("SIMSHU1", 200, point(20), deck(45));
    assertPhase("21:00", UNCERTAINTY);
    assertPhase("22:00", ALERT);
    assertPhase("23:00", DISTRESS);
    assertThatThrownBy(() -> new PhaseTimes(two, one, two)).hasMessageContaining("in order");
    assertThatThrownBy(() -> new PhaseTimes(one, two, one)).hasMessageContaining("in order");
    assertThatThrownBy(() -> new PhaseTimes(one.negated(), two, two))
        .hasMessageContaining("in order");
  }

  private void assertOpen(AlertSeverity severity, AlertState state) {
    List<OperationalAlert> open = alerts.listOpen();
    assertThat(open).hasSize(1);
    assertThat(open.getFirst().category()).isEqualTo(AlertCategory.OFFSHORE);
    assertThat(open.getFirst().severity()).isEqualTo(severity);
    assertThat(open.getFirst().state()).isEqualTo(state);
  }

  private void assertPhase(String time, AlertingPhase expected) {
    at(time);
    List<AlertingPhase> phases =
        service.status().inPhase().stream()
            .map(FlightInPhase::assessment)
            .map(assessment -> assessment.current().phase())
            .toList();
    assertThat(phases).as(time).isEqualTo(expected == null ? List.of() : List.of(expected));
  }

  /** Sets the clock to minutes and seconds after the take-off, and runs both threads once. */
  private void at(String time) {
    String[] parts = time.split(":");
    now = OFF.plusSeconds(Integer.parseInt(parts[0]) * 60L + Integer.parseInt(parts[1]));
    service.synchronize();
    service.evaluate();
    service.synchronize();
  }

  private List<String> recorded() {
    return log.phases.stream()
        .map(
            phase -> {
              long after = Duration.between(OFF, phase.start().since()).toSeconds();
              return "%s %02d:%02d %s"
                  .formatted(phase.start().phase(), after / 60, after % 60, phase.start().cause());
            })
        .toList();
  }

  private OffshoreAlertingService newService(AlertLifecycleService newAlerts) {
    return new OffshoreAlertingService(log, monitor, AlertingRules.DENMARK, newAlerts, clock);
  }

  private OffshoreFlight report(OffshoreFlight flight, Kind kind, int minute, Integer estimate) {
    Instant time = OFF.plus(Duration.ofMinutes(minute));
    Instant next = estimate == null ? null : OFF.plus(Duration.ofMinutes(estimate));
    Integer stop = kind == Kind.LANDING ? 1 : null;
    OffshoreFlight reported =
        flight.report(new FlightReport(kind, time, stop, next), "op-7", time);
    log.append(reported);
    return reported;
  }

  private OffshoreFlight active(String callsign, int endurance, RouteStop... stops) {
    FlightPlan plan =
        new FlightPlan(
            Callsign.of(callsign),
            DataProvenance.SIMULATED,
            OFF,
            new Place(Place.Kind.AERODROME, "EKEB", Wgs84Position.of(55.5, 8.5)),
            new ArrayList<>(List.of(stops)),
            endurance,
            12,
            null);
    OffshoreFlight flight = OffshoreFlight.file(plan, "op-7", OFF).depart(OFF, "op-7", OFF);
    log.append(flight);
    return flight;
  }

  private static RouteStop point(int minutes) {
    return stop(Place.Kind.POINT, minutes);
  }

  private static RouteStop deck(int minutes) {
    return stop(Place.Kind.HELIDECK, minutes);
  }

  private static RouteStop stop(Place.Kind kind, int minutes) {
    Wgs84Position position = Wgs84Position.of(55.5, 8.5 - minutes * 0.05);
    return new RouteStop(new Place(kind, "at " + minutes, position), minutes);
  }
}
