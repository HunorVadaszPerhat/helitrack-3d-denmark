package dk.helitrack.domain.offshore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import dk.helitrack.domain.model.Callsign;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.offshore.FlightMonitor.CallKind;
import dk.helitrack.domain.offshore.FlightMonitor.ExpectedCall;
import dk.helitrack.domain.offshore.FlightMonitor.Fix;
import dk.helitrack.domain.offshore.FlightMonitor.PointOfNoReturn;
import dk.helitrack.domain.offshore.FlightMonitor.ReturnState;
import dk.helitrack.domain.offshore.FlightReport.Kind;
import dk.helitrack.domain.prediction.Wgs84Ellipsoid;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Expected calls, ETA drift and point of no return (Sub-Task 3.5.2). */
class FlightMonitorTest {

  private static final Instant OFF = Instant.parse("2027-01-02T10:00:00Z");
  private static final Instant LATE = OFF.plus(Duration.ofHours(12));
  private static final double NM = 1_852;

  private final FlightMonitor monitor = new FlightMonitor(MonitoringRules.DENMARK);

  @ParameterizedTest(name = "{0} min to the next point: {1} after {2} min")
  @CsvSource({
    "20, POSITION, 20",
    "21, OPERATIONS_NORMAL, 15",
    "64, OPERATIONS_NORMAL, 15",
  })
  @DisplayName("3.5.2: more than 20 min between points, so a call 15 min after the last report")
  void operationsNormalOnLongLegs(int minutes, CallKind kind, int expected) {
    assertCall(active(point(40, minutes), deck(80, minutes + 30)), kind, 1, expected);
  }

  @Test
  @DisplayName("3.5.2: the 15 min start again with every report, until the point comes first")
  void everyReportStartsTheTimerAgain() {
    OffshoreFlight flight = active(point(80, 41), deck(100, 51));
    flight = report(flight, Kind.OPERATIONS_NORMAL, 13, null, null);
    assertCall(flight, CallKind.OPERATIONS_NORMAL, 1, 28);
    flight = report(flight, Kind.OPERATIONS_NORMAL, 28, null, null);
    assertCall(flight, CallKind.POSITION, 1, 41); // Sooner than 43
    flight = report(flight, Kind.POSITION, 41, 1, null);
    assertCall(flight, CallKind.ARRIVAL, 2, 51); // 10 min: no call in between
  }

  @Test
  @DisplayName("3.5.2: a new estimate can turn a short leg into a long one")
  void estimateDecidesAboutTheLeg() {
    OffshoreFlight flight = active(point(40, 20), deck(80, 40));
    flight = report(flight, Kind.OPERATIONS_NORMAL, 5, null, 25);
    assertCall(flight, CallKind.OPERATIONS_NORMAL, 1, 20);
    assertThat(flight.progress().delay()).isEqualTo(Duration.ofMinutes(5));
    assertThat(flight.eta(2)).isEqualTo(at(45));
  }

  @Test
  @DisplayName("3.5.2: a late point makes everything behind it late")
  void delayIsCarriedOn() {
    OffshoreFlight flight = report(active(point(40, 20), deck(80, 40)), Kind.POSITION, 26, 1, null);
    assertThat(flight.eta(1)).isEqualTo(at(26));
    assertThat(flight.eta(2)).isEqualTo(at(46));
    assertCall(flight, CallKind.ARRIVAL, 2, 46);
  }

  @Test
  @DisplayName("Radar service: no position reports, but always the arrival message")
  void radarService() {
    OffshoreFlight flight = active(point(40, 20), deck(80, 40), aerodrome(160, 100));
    flight = report(flight, Kind.RADAR_SERVICE_ON, 3, null, null);
    assertCall(flight, CallKind.ARRIVAL, 2, 40);

    // The point passed unreported. So the crew has to say where it is when the service ends.
    OffshoreFlight onRadar = flight;
    assertThatThrownBy(() -> report(onRadar, Kind.RADAR_SERVICE_OFF, 25, null, null))
        .hasMessageContaining("The estimate for P40 has passed. Report P40 first");
    flight = report(flight, Kind.POSITION, 21, 1, null);
    assertCall(flight, CallKind.ARRIVAL, 2, 41);
    flight = report(flight, Kind.RADAR_SERVICE_OFF, 25, null, 50);
    assertCall(flight, CallKind.OPERATIONS_NORMAL, 2, 40);
    flight = report(flight, Kind.RADAR_SERVICE_ON, 26, null, null);
    flight = report(flight, Kind.LANDING, 48, 2, null);
    assertThat(flight.progress().radarService()).isFalse();
  }

  @Test
  @DisplayName("HT-OFF-01: on deck too, something is expected, and time there is not flying time")
  void onDeck() {
    OffshoreFlight flight = active(deck(40, 20), deck(50, 45), aerodrome(90, 80));
    flight = report(flight, Kind.LANDING, 20, 1, null);
    assertCall(flight, CallKind.TAKE_OFF, 2, 45);
    OffshoreFlight onDeck = flight;
    assertThatThrownBy(() -> report(onDeck, Kind.RADAR_SERVICE_ON, 30, null, null))
        .hasMessage("SIMSHU1 is on D40. Report the take-off first");
    // The crew may stay longer than planned, and can say so.
    assertCall(report(onDeck, Kind.OPERATIONS_NORMAL, 30, null, 60), CallKind.TAKE_OFF, 2, 60);
    assertThatThrownBy(() -> report(onDeck, Kind.TAKE_OFF, 38, null, null))
        .hasMessage("Enter when the crew expects to be at D50");
    flight = report(flight, Kind.TAKE_OFF, 38, null, 44);
    assertCall(flight, CallKind.ARRIVAL, 2, 44); // 6 min in the air, although 24 since the landing
    OffshoreFlight inTheAir = flight;
    assertThatThrownBy(() -> report(inTheAir, Kind.TAKE_OFF, 39, null, 45))
        .hasMessage("SIMSHU1 is in the air already");
  }

  @Test
  @DisplayName("Without a report the next call stays where it was, so it becomes overdue")
  void overdueCallsStay() {
    OffshoreFlight flight = active(point(40, 20), deck(80, 40));
    OffshoreFlight refueled = flight.revise(plan(300, 120, stops(flight)), "op-7", LATE);
    assertCall(refueled, CallKind.POSITION, 1, 20);
    assertThat(refueled.report()).isNull();
  }

  @Test
  @DisplayName("Reports that would hide an overdue aircraft are refused")
  void wrongReports() {
    OffshoreFlight flight = active(point(40, 20), deck(80, 40), aerodrome(160, 100));
    assertRefused(flight, Kind.OPERATIONS_NORMAL, 21, null, null, "estimate for P40 has passed");
    assertRefused(flight, Kind.OPERATIONS_NORMAL, 10, null, 9, "later than the report");
    assertRefused(flight, Kind.OPERATIONS_NORMAL, 10, null, 81, "more than an hour later");
    assertRefused(flight, Kind.POSITION, 20, 1, 24, "40 NM from P40, but estimated only 4 min");
    assertRefused(flight, Kind.POSITION, 20, 2, null, "D80 needs a landing");
    assertRefused(flight, Kind.LANDING, 20, 1, null, "P40 is a reporting point");
    assertRefused(flight, Kind.LANDING, 90, 3, null, "Record the arrival");
    assertRefused(flight, Kind.POSITION, 20, 4, null, "no stop 4");
    assertRefused(flight, Kind.POSITION, 20, null, null, "Say which place");
    assertRefused(flight, Kind.OPERATIONS_NORMAL, 20, 1, null, "Only a position or landing");
    assertRefused(flight, Kind.OPERATIONS_NORMAL, 722, null, null, "in the future");

    OffshoreFlight landed = report(flight, Kind.LANDING, 38, 2, null); // P40 was left out
    assertThat(landed.progress().reachedAt()).containsOnlyKeys(2);
    OffshoreFlight off = report(landed, Kind.TAKE_OFF, 50, null, 95);
    assertRefused(off, Kind.POSITION, 55, 1, null, "P40 was reached already, or left out");
    assertRefused(off, Kind.OPERATIONS_NORMAL, 49, null, null, "older than the last one");
    assertThatThrownBy(() -> off.arrive(at(49), "op-7", LATE))
        .hasMessageContaining("before the last report");
    assertThatThrownBy(
            () -> off.revise(plan(200, 120, point(30, 20), deck(80, 40), deck(90, 60)), "op", LATE))
        .hasMessage("Stops that were reached already cannot change");
  }

  @Test
  @DisplayName("3.5.2: point of no return, worked example: 50 min, 117 NM")
  void pointOfNoReturnWithHeadwindHome() {
    // 210 NM in 90 min is 140 kt, with 120 kt airspeed: 20 kt tailwind out, 100 kt home.
    // 150 min of fuel less 30 min reserve: 120 x 100 / (140 + 100) = 50 min, and 50 min x 140 kt.
    PointOfNoReturn point = noReturn(active(150, 120, deck(210, 90)), 0);
    assertThat(point.state()).isEqualTo(ReturnState.POSSIBLE);
    assertThat(point.returnTo().name()).isEqualTo("EKEB");
    assertThat(point.at()).isBetween(at(50).minusSeconds(2), at(50).plusSeconds(2));
    assertThat(point.nauticalMiles()).isCloseTo(116.7, within(0.1));
  }

  @Test
  @DisplayName("3.5.2: points on the way do not change it, and it passes with time")
  void pointOfNoReturnOverSeveralLegs() {
    OffshoreFlight flight = active(150, 120, point(70, 30), deck(210, 90));
    assertThat(noReturn(flight, 0).nauticalMiles()).isCloseTo(116.7, within(0.1));
    flight = report(flight, Kind.POSITION, 30, 1, null);
    assertThat(noReturn(flight, 49).state()).isEqualTo(ReturnState.POSSIBLE);
    assertThat(noReturn(flight, 51).state()).isEqualTo(ReturnState.NO_LONGER);
    assertThat(noReturn(flight, 51).at()).isNotNull();
  }

  @Test
  @DisplayName("3.5.2: a tailwind home is not counted on, and a delay brings the point closer")
  void pointOfNoReturnIsCautious() {
    // 100 kt out with 120 kt airspeed. Home with 120 kt, not 140: 120 x 120 / 220 = 65.5 min.
    PointOfNoReturn point = noReturn(active(150, 120, deck(200, 120)), 0);
    assertThat(Duration.between(OFF, point.at()).toSeconds()).isCloseTo(3_927, within(2L));
    OffshoreFlight slower =
        report(active(150, 120, deck(200, 120)), Kind.OPERATIONS_NORMAL, 15, null, 150);
    assertThat(noReturn(slower, 15).nauticalMiles()).isLessThan(point.nauticalMiles());
  }

  @Test
  void pointOfNoReturnAtTheEdges() {
    assertThat(noReturn(active(200, 120, deck(100, 50)), 0).state()).isEqualTo(ReturnState.ALWAYS);
    // Less fuel than the reserve: no turning back from the start.
    assertThat(noReturn(active(25, 120, deck(40, 20)), 0).state())
        .isEqualTo(ReturnState.NO_LONGER);
    assertThat(monitor.pointOfNoReturn(active(150, null, deck(210, 90)), OFF)).isEmpty();

    // After a landing it is about the way back to that deck, and unknown while on it.
    OffshoreFlight flight = active(150, 120, deck(100, 50), deck(150, 80), aerodrome(290, 190));
    flight = report(flight, Kind.LANDING, 50, 1, null);
    assertThat(monitor.pointOfNoReturn(flight, at(51))).isEmpty();
    flight = report(flight, Kind.TAKE_OFF, 60, null, 85);
    assertThat(noReturn(flight, 60).returnTo().name()).isEqualTo("D100");
    assertThat(noReturn(flight, 60).state()).isEqualTo(ReturnState.ALWAYS);
    flight = report(flight, Kind.LANDING, 85, 2, null);
    flight = report(flight, Kind.TAKE_OFF, 90, null, 160);
    // 140 NM in 70 min is 120 kt, no wind. 30 min left without the reserve: 15 out, 15 back.
    assertThat(noReturn(flight, 90).at()).isBetween(at(105).minusSeconds(3), at(105).plusSeconds(3));
  }

  @Test
  @DisplayName("3.5.2: ETA drift, from the speed towards the next stop in the air picture")
  void trackEstimate() {
    OffshoreFlight flight = active(point(100, 50), deck(150, 75));
    // Ten minutes after the take-off, 20 NM out at 100 kt: 80 NM to go take 48 min, 8 too many.
    FlightMonitor.TrackEstimate slow = monitor.trackEstimate(flight, fix(20, 100, 270, 10)).get();
    assertThat(slow.later().toSeconds()).isCloseTo(480, within(10L));
    assertThat(slow.newEstimateNeeded()).isTrue();
    FlightMonitor.TrackEstimate good = monitor.trackEstimate(flight, fix(20, 118, 270, 10)).get();
    assertThat(good.newEstimateNeeded()).isFalse();
    FlightMonitor.TrackEstimate fast = monitor.trackEstimate(flight, fix(20, 130, 270, 10)).get();
    assertThat(fast.later()).isNegative();
    assertThat(fast.newEstimateNeeded()).isTrue();
    // The last seconds before the point
    assertThat(monitor.trackEstimate(flight, fix(99.9, 120, 270, 50))).isPresent();

    assertThat(monitor.trackEstimate(flight, fix(20, 120, 90, 10))).isEmpty();
    assertThat(monitor.trackEstimate(flight, fix(20, 120, 0, 10))).isEmpty();
    assertThat(monitor.trackEstimate(flight, fix(20, 10, 270, 10))).isEmpty();
    assertThat(monitor.trackEstimate(flight, fix(20, 0, 270, 10))).isEmpty();
  }

  @Test
  void onlyActiveFlightsAreExpectedToCall() {
    OffshoreFlight planned = OffshoreFlight.file(plan(200, 120, deck(40, 20)), "op-7", OFF);
    assertThat(monitor.nextCall(planned)).isEmpty();
    assertThat(monitor.nextCall(active(deck(40, 20)).arrive(at(20), "op-7", LATE))).isEmpty();
  }

  @Test
  void wrongRules() {
    Duration zero = Duration.ZERO;
    Duration twenty = Duration.ofMinutes(20);
    assertThatThrownBy(() -> new MonitoringRules(twenty, zero, zero, zero))
        .hasMessageContaining("operations-normal");
    assertThatThrownBy(() -> new MonitoringRules(twenty, twenty.plusSeconds(1), zero, zero))
        .hasMessageContaining("operations-normal");
    assertThatThrownBy(() -> new MonitoringRules(twenty, twenty, twenty.negated(), zero))
        .hasMessageContaining("negative");
  }

  private void assertCall(OffshoreFlight flight, CallKind kind, int stop, int minute) {
    assertThat(monitor.nextCall(flight)).contains(new ExpectedCall(kind, stop, at(minute)));
  }

  private static void assertRefused(
      OffshoreFlight flight, Kind kind, int minute, Integer stop, Integer next, String message) {
    assertThatThrownBy(() -> report(flight, kind, minute, stop, next))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining(message);
  }

  private PointOfNoReturn noReturn(OffshoreFlight flight, int minute) {
    return monitor.pointOfNoReturn(flight, at(minute)).orElseThrow();
  }

  private static OffshoreFlight report(
      OffshoreFlight flight, Kind kind, int minute, Integer stop, Integer next) {
    FlightReport report =
        new FlightReport(kind, at(minute), stop, next == null ? null : at(next));
    return flight.report(report, "op-7", LATE);
  }

  private static OffshoreFlight active(RouteStop... stops) {
    return active(200, 120, stops);
  }

  private static OffshoreFlight active(int endurance, Integer cruise, RouteStop... stops) {
    return OffshoreFlight.file(plan(endurance, cruise, stops), "op-7", OFF)
        .depart(OFF, "op-7", OFF);
  }

  private static FlightPlan plan(int endurance, Integer cruise, RouteStop... stops) {
    return new FlightPlan(
        Callsign.of("SIMSHU1"),
        DataProvenance.SIMULATED,
        OFF,
        new Place(Place.Kind.AERODROME, "EKEB", west(0)),
        List.of(stops),
        endurance,
        12,
        cruise);
  }

  private static RouteStop[] stops(OffshoreFlight flight) {
    return flight.plan().stops().toArray(RouteStop[]::new);
  }

  /** All places lie on one line to the west, and their names say how far. */
  private static RouteStop point(int miles, int minutes) {
    return new RouteStop(new Place(Place.Kind.POINT, "P" + miles, west(miles)), minutes);
  }

  private static RouteStop deck(int miles, int minutes) {
    return new RouteStop(new Place(Place.Kind.HELIDECK, "D" + miles, west(miles)), minutes);
  }

  private static RouteStop aerodrome(int miles, int minutes) {
    return new RouteStop(new Place(Place.Kind.AERODROME, "A" + miles, west(miles)), minutes);
  }

  private static Fix fix(double miles, double knots, double track, int minute) {
    return new Fix(west(miles), knots * NM / 3_600, track, at(minute));
  }

  private static Wgs84Position west(double miles) {
    Wgs84Ellipsoid.DirectResult point = Wgs84Ellipsoid.direct(55.5, 8.5, 270, miles * NM);
    return Wgs84Position.of(point.latitudeDegrees(), point.longitudeDegrees());
  }

  private static Instant at(int minute) {
    return OFF.plus(Duration.ofMinutes(minute));
  }
}
