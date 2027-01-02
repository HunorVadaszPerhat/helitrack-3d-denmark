package dk.helitrack.application.offshore;

import static dk.helitrack.domain.release.ReleaseLabel.RESTRICTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import dk.helitrack.application.alert.AlertLifecycleService;
import dk.helitrack.application.altimetry.RegionalAltimetryService;
import dk.helitrack.application.offshore.OffshoreSearchService.HelicopterInRange;
import dk.helitrack.application.offshore.OffshoreSearchService.SearchArea;
import dk.helitrack.application.offshore.OffshoreSearchService.Settings;
import dk.helitrack.application.traffic.InMemoryTrackStore;
import dk.helitrack.domain.classification.AircraftClass;
import dk.helitrack.domain.classification.AircraftClassification;
import dk.helitrack.domain.classification.ClassificationConfidence;
import dk.helitrack.domain.classification.ClassificationReason;
import dk.helitrack.domain.model.Callsign;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.GroundSpeed;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.ReportQuality;
import dk.helitrack.domain.model.SpeedUnit;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.offshore.AlertingRules;
import dk.helitrack.domain.offshore.FlightMonitor;
import dk.helitrack.domain.offshore.FlightPlan;
import dk.helitrack.domain.offshore.FlightReport;
import dk.helitrack.domain.offshore.LastPosition.Source;
import dk.helitrack.domain.offshore.MonitoringRules;
import dk.helitrack.domain.offshore.OffshoreFlight;
import dk.helitrack.domain.offshore.Place;
import dk.helitrack.domain.offshore.RouteStop;
import dk.helitrack.domain.offshore.SearchConditions;
import dk.helitrack.domain.offshore.SearchConditions.Current;
import dk.helitrack.domain.offshore.SearchConditions.Position;
import dk.helitrack.domain.offshore.SearchConditions.Wind;
import dk.helitrack.domain.offshore.SearchObject;
import dk.helitrack.domain.offshore.SearchPattern.Kind;
import dk.helitrack.domain.offshore.SearchRules;
import dk.helitrack.domain.offshore.SearchRules.Leeway;
import dk.helitrack.domain.release.AircraftLabels;
import dk.helitrack.domain.release.ReleaseLabel;
import dk.helitrack.domain.weather.WeatherObservation;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Scenario S4: an inbound flight misses its operations-normal call, and a search area appears
 * (Sub-Task 3.5.4). It left the deck at 10:00, so the call is due at 10:15 and missing from 10:18.
 */
class OffshoreSearchServiceTest {

  private static final Instant OFF = Instant.parse("2027-01-02T10:00:00Z");
  private static final SurveillanceSource SIMULATOR = SurveillanceSource.simulated("sim");
  private static final AircraftClassification HELICOPTER = classified(AircraftClass.HELICOPTER);
  private static final Wgs84Position DECK = Wgs84Position.of(56, 6);

  private Instant now = OFF;
  private final Clock clock = mock(Clock.class);
  private final FakeOffshoreFlightLog flights = new FakeOffshoreFlightLog();
  private final FakeSearchLog searches = new FakeSearchLog();
  private final RegionalAltimetryService weather = mock(RegionalAltimetryService.class);
  private final FlightMonitor monitor = new FlightMonitor(MonitoringRules.DENMARK);
  private InMemoryTrackStore tracks;
  private OffshoreAlertingService alerting;
  private OffshoreSearchService service;
  private AircraftLabels labels = new AircraftLabels(Set.of());

  OffshoreSearchServiceTest() {
    when(clock.instant()).thenAnswer(call -> now);
    weather(station(270.0, 20.0, true));
    start();
  }

  @Test
  @DisplayName("S4: the area appears with the alarm, around the last position, and grows")
  void searchArea() {
    active(DataProvenance.SIMULATED);
    see(SIMULATOR, "458801", "SIMSHU1", 6.5, 120.0, HELICOPTER);
    round(at("10:00"));
    round(at("10:10"));
    assertThat(service.areas(RESTRICTED).areas()).as("nobody is missing yet").isEmpty();

    SearchArea area = areaAt("10:20");
    assertThat(area.last().source()).isEqualTo(Source.TRACK);
    assertThat(area.last().at()).isEqualTo(OFF);
    assertThat(area.last().position()).isEqualTo(Wgs84Position.of(56, 6.5));
    assertThat(area.object()).isEqualTo(SearchObject.LIFE_RAFT);
    assertThat(area.wind().station().stationName()).isEqualTo("Thyborøn");
    assertThat(area.circles())
        .extracting(circle -> circle.at().toString().substring(11, 16))
        .containsExactly("10:20", "10:30", "10:50", "11:20");
    assertThat(area.circles()).extracting(SearchRules.Circle::radiusNm).isSorted();
    // 20 minutes at 0.998 kt to the east-south-east
    assertThat(area.circles().getFirst().driftNm()).isCloseTo(0.3327, within(0.0001));
    assertThat(area.circles().getFirst().centre().longitudeDegrees()).isGreaterThan(6.5);
  }

  @Test
  @DisplayName("The circle does not hold an aircraft that flew on, so the distance is stated")
  void flownOn() {
    active(DataProvenance.SIMULATED);
    see(SIMULATOR, "458801", "SIMSHU1", 6.5, 120.0, HELICOPTER);
    assertThat(areaAt("10:20").flownOn())
        .isEqualTo(new OffshoreSearchService.FlownOn(30, "EKEB", at("10:15")));
    now = at("10:16");
    see(SIMULATOR, "458801", "SIMSHU1", 6.9, 120.0, HELICOPTER);
    assertThat(areaAt("10:20").flownOn()).as("seen after the missed call").isNull();
  }

  @Test
  @DisplayName("Nobody answered: the aircraft could fly on until then, not until the next call")
  void flownOnUntilNoContact() {
    OffshoreFlight flight = active(DataProvenance.SIMULATED);
    now = at("10:06");
    flights.append(
        flight.report(
            new FlightReport(FlightReport.Kind.NO_CONTACT, at("10:06"), null, null), "op-7", now));
    SearchArea area = areaAt("10:07");
    assertThat(area.last().source()).isEqualTo(Source.REPORT);
    assertThat(area.flownOn().until()).isEqualTo(at("10:06"));
    assertThat(area.flownOn().nauticalMiles()).as("6 min at 130 kt").isEqualTo(13);
  }

  @Test
  @DisplayName("Never seen: the last position is the last place the crew has reported")
  void reportedPlace() {
    active(DataProvenance.SIMULATED);
    SearchArea area = areaAt("10:20");
    assertThat(area.last().source()).isEqualTo(Source.REPORT);
    assertThat(area.last().place()).isEqualTo("Deck-A");
    assertThat(area.last().position()).isEqualTo(DECK);
    assertThat(area.last().at()).isEqualTo(OFF);
    assertThat(area.last().errorNm()).isEqualTo(2.5);
  }

  @Test
  @DisplayName("3.5.4: the last position and the entries survive a restart")
  void restart() {
    OffshoreFlight flight = active(DataProvenance.SIMULATED);
    see(SIMULATOR, "458801", "SIMSHU1", 6.5, 120.0, HELICOPTER);
    SearchArea before = areaAt("10:20");
    service.enter(flight.id(), entry(1, null, new Current(0, 0.5), null));
    start();
    SearchArea after = areaAt("10:20");
    assertThat(after.last()).isEqualTo(before.last());
    assertThat(after.conditions().current()).isEqualTo(new Current(0, 0.5));
  }

  @Test
  @DisplayName("3.6.3: nor does a restart open a restricted position")
  void restrictedAfterRestart() {
    labels = new AircraftLabels(Set.of(Icao24.of("458806")));
    start();
    active(DataProvenance.SIMULATED);
    see(SIMULATOR, "458806", "SIMSHU1", 6.5, 120.0, HELICOPTER);
    for (boolean restarted : new boolean[] {false, true}) {
      if (restarted) {
        start();
      }
      SearchArea restricted = areaAt("10:20");
      assertThat(restricted.last().source()).isEqualTo(Source.TRACK);
      assertThat(restricted.label()).isEqualTo(RESTRICTED);
      SearchArea open = service.areas(ReleaseLabel.OPEN).areas().getFirst();
      assertThat(open.last().source()).isEqualTo(Source.REPORT);
      assertThat(open.label()).isEqualTo(ReleaseLabel.OPEN);
    }
  }

  @Test
  @DisplayName("Without the database the last position still moves, and is stored later")
  void databaseDown() {
    OffshoreFlight flight = active(DataProvenance.SIMULATED);
    round(at("10:01"));
    searches.down = true;
    see(SIMULATOR, "458801", "SIMSHU1", 6.7, 120.0, HELICOPTER);
    service.observe();
    assertThatThrownBy(service::synchronize).isInstanceOf(IllegalStateException.class);
    now = at("10:20");
    alerting.evaluate();
    assertThat(service.areas(RESTRICTED).areas().getFirst().last().position().longitudeDegrees())
        .isEqualTo(6.7);
    assertThatThrownBy(() -> service.enter(flight.id(), entry(1, null, null, null)))
        .hasMessageContaining("could not be recorded");
    searches.down = false;
    service.synchronize();
    assertThat(searches.seen.get(flight.id()).position().longitudeDegrees()).isEqualTo(6.7);
  }

  @Test
  @DisplayName("Rule 6: real and simulated aircraft and weather never mix")
  void provenance() {
    active(DataProvenance.LIVE);
    see(SIMULATOR, "458801", "SIMSHU1", 6.5, 120.0, HELICOPTER);
    see(SIMULATOR, "458802", "RESCUE1", 6.5, 120.0, HELICOPTER);
    SearchArea area = areaAt("10:20");
    assertThat(area.last().source()).isEqualTo(Source.REPORT);
    assertThat(area.helicopters()).isEmpty();
    assertThat(area.wind()).as("invented weather").isNull();
    assertThat(area.circles()).as("no wind, no drift").isEmpty();
    assertThat(area.drift()).isNull();
    weather(station(270.0, 20.0, false));
    assertThat(service.areas(RESTRICTED).areas().getFirst().circles()).hasSize(4);
    weather(station(null, 20.0, false));
    assertThat(service.areas(RESTRICTED).areas().getFirst().wind()).as("no direction").isNull();
  }

  @Test
  @DisplayName("3.5.4: helicopters in range, nearest first, without the missing one")
  void helicopters() {
    OffshoreFlight flight = active(DataProvenance.SIMULATED);
    see(SIMULATOR, "458801", "SIMSHU1", 6.0, 120.0, HELICOPTER);
    round(at("10:00"));
    now = at("10:20");
    see(SIMULATOR, "458802", "FAR", 11.0, 120.0, HELICOPTER); // 168 NM
    see(SIMULATOR, "458803", "SECOND", 7.0, 120.0, HELICOPTER);
    see(SIMULATOR, "458804", "FIRST", 6.5, 120.0, HELICOPTER);
    see(SIMULATOR, "458805", "PLANE", 6.2, 120.0, classified(AircraftClass.NON_HELICOPTER));
    see(SIMULATOR, "458806", "UNKNOWN", 6.2, 120.0, null);
    see(SIMULATOR, "458801", "OTHER", 6.1, 120.0, HELICOPTER); // the missing one itself
    see(SurveillanceSource.live("opensky"), "458807", "REAL", 6.2, 120.0, HELICOPTER);
    SearchArea area = areaAt("10:20");
    assertThat(area.helicopters())
        .extracting(HelicopterInRange::callsign)
        .containsExactly("FIRST", "SECOND");
    HelicopterInRange first = area.helicopters().getFirst();
    assertThat(first.nauticalMiles()).isCloseTo(16.5, within(0.2));
    assertThat(first.flightTime()).isBetween(Duration.ofMinutes(7), Duration.ofMinutes(8));
    service.enter(
        flight.id(), entry(1, null, null, new Position(Wgs84Position.of(56, 6), at("10:19"), 1)));
    assertThat(service.areas(RESTRICTED).areas().getFirst().helicopters())
        .as("a beacon position does not turn the missing one into a helper")
        .hasSize(2);
    now = at("10:22");
    assertThat(service.areas(RESTRICTED).areas().getFirst().helicopters()).as("too old").isEmpty();
  }

  @Test
  @DisplayName("An operator can enter wind, current, object and a beacon position")
  void entered() {
    OffshoreFlight flight = active(DataProvenance.SIMULATED);
    areaAt("10:20");
    Position beacon = new Position(Wgs84Position.of(56.1, 6.8), at("10:19"), 2);
    service.enter(
        flight.id(), entry(1, new Wind(180, 30), new Current(90, 1), beacon));
    SearchArea area = service.areas(RESTRICTED).areas().getFirst();
    assertThat(area.last().source()).isEqualTo(Source.ENTERED);
    assertThat(area.last().errorNm()).isEqualTo(2);
    assertThat(area.flownOn()).isNull();
    assertThat(area.wind().station()).isNull();
    assertThat(area.wind().wind()).isEqualTo(new Wind(180, 30));
    assertThat(area.object()).isEqualTo(SearchObject.PERSON_IN_WATER);

    // A kept position does not have to be newer than what was seen since. A new one does.
    see(SIMULATOR, "458801", "SIMSHU1", 7.0, 120.0, HELICOPTER);
    round(at("10:20"));
    service.enter(flight.id(), entry(2, null, null, beacon));
    assertThat(service.areas(RESTRICTED).areas().getFirst().last().source()).isEqualTo(Source.TRACK);
    Position older = new Position(beacon.position(), at("10:18"), 2);
    assertThatThrownBy(() -> service.enter(flight.id(), entry(3, null, null, older)))
        .hasMessageContaining("newer position from 2027-01-02T10:20:00Z");
    Position future = new Position(beacon.position(), at("10:22"), 2);
    assertThatThrownBy(() -> service.enter(flight.id(), entry(3, null, null, future)))
        .hasMessageContaining("future");
  }

  @Test
  void refusedEntries() {
    OffshoreFlight flight = active(DataProvenance.SIMULATED);
    areaAt("10:20");
    service.enter(flight.id(), entry(1, null, null, null));
    for (int entry : List.of(1, 3)) {
      assertThatThrownBy(() -> service.enter(flight.id(), entry(entry, null, null, null)))
          .hasMessageContaining("changed by somebody else");
    }
    assertThatThrownBy(() -> service.enter(UUID.randomUUID(), entry(1, null, null, null)))
        .hasMessageContaining("no such flight");
    flights.append(flight.arrive(at("10:20"), "op-7", now));
    assertThatThrownBy(() -> service.enter(flight.id(), entry(2, null, null, null)))
        .hasMessageContaining("ARRIVED");
    round(at("10:21"));
    assertThat(service.areas(RESTRICTED).areas()).as("found").isEmpty();
  }

  /** As after a start of the application: the air picture and the memory are empty. */
  @Test
  @DisplayName("3.5.5: a pattern covers the circle of its time and starts along the drift")
  void pattern() {
    OffshoreFlight flight = active(DataProvenance.SIMULATED);
    see(SIMULATOR, "458801", "SIMSHU1", 6.5, 120.0, HELICOPTER);
    SearchArea area = areaAt("10:20");
    OffshoreSearchService.PlannedPattern planned =
        service.pattern(
            RESTRICTED, flight.id(), Kind.EXPANDING_SQUARE, Duration.ofMinutes(30), 1, 90);
    assertThat(planned.circle()).isEqualTo(area.circles().get(2));
    assertThat(planned.pattern().start()).isEqualTo(planned.circle().centre());
    assertThat(planned.pattern().legs().getFirst().courseDegrees()).as("the drift").isEqualTo(107);
    // 1+1+2+2+3+3+4+4+5 NM at 90 kt, and 15 % of the time on scene for other things
    assertThat(planned.pattern().lengthNm()).isEqualTo(25);
    assertThat(planned.flightTime()).isEqualTo(Duration.ofSeconds(1_000));
    assertThat(planned.onScene()).isEqualTo(Duration.ofMillis(1_176_471));
    assertThat(planned.driftMeanwhileNm()).as("at 0.998 kt").isCloseTo(0.2773, within(0.0001));
  }

  @Test
  @DisplayName("No pattern without an area, or with a speed or time that does not fit")
  void refusedPatterns() {
    OffshoreFlight flight = active(DataProvenance.SIMULATED);
    round(at("10:01"));
    assertRefused(flight, Duration.ZERO, 1, 90, "not missing");
    round(at("10:20"));
    assertRefused(flight, Duration.ofMinutes(20), 1, 90, "for this time");
    assertRefused(flight, Duration.ZERO, 1, 0.5, "search speed");
    assertRefused(flight, Duration.ZERO, 1, Double.NaN, "search speed");
    assertRefused(flight, Duration.ZERO, 0, 90, "track spacing");
    weather(station(null, null, true));
    assertRefused(flight, Duration.ZERO, 1, 90, "wind is unknown");
  }

  private void assertRefused(
      OffshoreFlight flight, Duration ahead, double spacing, double knots, String why) {
    assertThatThrownBy(
            () -> service.pattern(RESTRICTED, flight.id(), Kind.SECTOR, ahead, spacing, knots))
        .isInstanceOf(OffshoreFlightException.class)
        .hasMessageContaining(why);
  }

  private void start() {
    tracks = new InMemoryTrackStore(clock, labels);
    alerting =
        new OffshoreAlertingService(
            flights, monitor, AlertingRules.DENMARK, new AlertLifecycleService(), clock);
    service =
        new OffshoreSearchService(
            alerting,
            flights,
            searches,
            tracks,
            labels,
            weather,
            new SearchRules(
                Map.of(
                    SearchObject.LIFE_RAFT, new Leeway(3.39, 1.49),
                    SearchObject.PERSON_IN_WATER, new Leeway(0.96, 0.54)),
                2, 46, 1, 30, 0.1, 1.1),
            new Settings(1.5, 2.5, 140, Duration.ofMinutes(60)),
            clock);
  }

  private void round(Instant time) {
    now = time;
    alerting.synchronize();
    alerting.evaluate();
    service.observe();
    service.synchronize();
  }

  /** The area at this time, after a round now, while what was just seen is still fresh. */
  private SearchArea areaAt(String time) {
    round(now);
    round(at(time));
    return service.areas(RESTRICTED).areas().getFirst();
  }

  private OffshoreFlight active(DataProvenance provenance) {
    OffshoreFlight flight =
        OffshoreFlight.file(
                new FlightPlan(
                    Callsign.of("SIMSHU1"),
                    provenance,
                    OFF,
                    new Place(Place.Kind.HELIDECK, "Deck-A", DECK),
                    List.of(
                        new RouteStop(
                            new Place(
                                Place.Kind.AERODROME, "EKEB", Wgs84Position.of(55.5259, 8.5534)),
                            45)),
                    200,
                    12,
                    130),
                "op-7",
                OFF)
            .depart(OFF, "op-7", OFF);
    flights.append(flight);
    return flight;
  }

  private void see(
      SurveillanceSource source,
      String icao24,
      String callsign,
      double longitude,
      Double knots,
      AircraftClassification classification) {
    tracks.upsert(
        new PositionReport(
            Icao24.of(icao24),
            now,
            now,
            source,
            Wgs84Position.of(56, longitude),
            null,
            null,
            Callsign.of(callsign),
            null,
            GroundSpeed.of(knots, SpeedUnit.KNOTS),
            null,
            null,
            ReportQuality.unknown(false)),
        classification);
  }

  private void weather(WeatherObservation observation) {
    when(weather.observationAt(anyDouble(), anyDouble())).thenReturn(Optional.of(observation));
  }

  private WeatherObservation station(Double from, Double knots, boolean simulated) {
    return new WeatherObservation(
        "06052", "Thyborøn", 56.7, 8.2, 1013, knots, from, null, null, null, OFF, OFF, "test",
        simulated);
  }

  private SearchConditions entry(int number, Wind wind, Current current, Position position) {
    return new SearchConditions(
        number, SearchObject.PERSON_IN_WATER, wind, current, position, "op-7", now);
  }

  private static AircraftClassification classified(AircraftClass kind) {
    return new AircraftClassification(
        kind,
        ClassificationConfidence.HIGH,
        ClassificationReason.values()[0],
        "test",
        null,
        null);
  }

  private static Instant at(String time) {
    return Instant.parse("2027-01-02T" + time + ":00Z");
  }
}
