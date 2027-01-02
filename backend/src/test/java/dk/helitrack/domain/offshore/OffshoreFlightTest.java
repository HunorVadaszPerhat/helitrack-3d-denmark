package dk.helitrack.domain.offshore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dk.helitrack.domain.model.Callsign;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.offshore.OffshoreFlight.Status;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class OffshoreFlightTest {

  private static final Instant NOW = Instant.parse("2027-01-02T10:00:00Z");
  private static final Instant PLANNED = Instant.parse("2027-01-02T10:30:00Z");
  private static final Place ESBJERG = place(Place.Kind.AERODROME, "EKEB", 55.5259, 8.5534);
  private static final Place POINT = place(Place.Kind.POINT, "Halfway", 55.6, 6.7);
  private static final Place DECK = place(Place.Kind.HELIDECK, "Deck-A", 55.7, 4.8);
  private static final List<RouteStop> ROUTE =
      List.of(new RouteStop(POINT, 32), new RouteStop(DECK, 64), new RouteStop(ESBJERG, 140));

  @ParameterizedTest(name = "endurance {0}, on board {1}: {2}")
  @CsvSource({
    ",,SIMSHU1 cannot depart without the endurance and the number of people on board",
    "200,,SIMSHU1 cannot depart without the number of people on board",
    ",12,SIMSHU1 cannot depart without the endurance"
  })
  @DisplayName("3.5.1: a flight cannot go active without endurance and a number on board")
  void incompleteFlightCannotDepart(Integer endurance, Integer people, String message) {
    OffshoreFlight planned = OffshoreFlight.file(plan(endurance, people), "op-7", NOW);
    assertThatThrownBy(() -> planned.depart(NOW, "op-7", NOW))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage(message);
    // There is no way around the step either.
    for (Status status : List.of(Status.ACTIVE, Status.ARRIVED)) {
      assertThatThrownBy(
              () ->
                  new OffshoreFlight(
                      planned.id(),
                      2,
                      status,
                      planned.plan(),
                      NOW,
                      status == Status.ARRIVED ? NOW : null,
                      Progress.start(NOW),
                      null,
                      "op-7",
                      NOW))
          .hasMessage(message);
    }
    // Nor can an active flight lose what it had.
    OffshoreFlight active =
        OffshoreFlight.file(plan(200, 12), "op-7", NOW).depart(NOW, "op-7", NOW);
    assertThatThrownBy(() -> active.revise(plan(endurance, people), "op-7", NOW))
        .hasMessage(message);
  }

  @Test
  @DisplayName("3.5.1: from the plan to the arrival message, every step is a new version")
  void wholeFlight() {
    OffshoreFlight planned = OffshoreFlight.file(plan(null, null), "op-7", NOW);
    assertThat(planned.plan().missing()).containsExactly(FlightPlan.Required.values());
    assertThat(planned.fuelUntil()).isNull();

    OffshoreFlight complete = planned.revise(plan(200, 12), "op-7", NOW);
    assertThat(complete.status()).isEqualTo(Status.PLANNED);
    assertThat(complete.eta(2)).isEqualTo("2027-01-02T11:34:00Z");
    assertThat(complete.fuelUntil()).isEqualTo("2027-01-02T13:50:00Z");

    // Ten minutes late: every ETA and the end of the fuel move with it.
    Instant takeOff = PLANNED.plusSeconds(600);
    OffshoreFlight active = complete.depart(takeOff, "op-8", takeOff.plusSeconds(60));
    assertThat(active.status()).isEqualTo(Status.ACTIVE);
    assertThat(active.departedAt()).isEqualTo(takeOff);
    assertThat(active.eta(2)).isEqualTo("2027-01-02T11:44:00Z");
    assertThat(active.fuelUntil()).isEqualTo("2027-01-02T14:00:00Z");

    OffshoreFlight fewer = active.revise(plan(200, 5), "op-8", takeOff.plusSeconds(4_000));
    assertThat(fewer.plan().peopleOnBoard()).isEqualTo(5);
    assertThat(fewer.departedAt()).isEqualTo(takeOff);

    Instant arrival = takeOff.plusSeconds(8_400);
    OffshoreFlight arrived = fewer.arrive(arrival, " op-9 ", arrival);
    assertThat(arrived.status()).isEqualTo(Status.ARRIVED);
    assertThat(arrived.closedAt()).isEqualTo(arrival);
    assertThat(arrived.changedBy()).isEqualTo("op-9");
    assertThat(List.of(planned, complete, active, fewer, arrived))
        .extracting(OffshoreFlight::version)
        .containsExactly(1, 2, 3, 4, 5);
    assertThat(arrived.id()).isEqualTo(planned.id());
  }

  @Test
  @DisplayName("HT-OFF-01: only the arrival message ends an active flight")
  void stepsInTheWrongOrder() {
    OffshoreFlight planned = OffshoreFlight.file(plan(200, 12), "op-7", NOW);
    OffshoreFlight active = planned.depart(NOW, "op-7", NOW);
    assertThatThrownBy(() -> active.cancel("op-7", NOW))
        .hasMessage("SIMSHU1 is ACTIVE and cannot be cancelled");
    assertThatThrownBy(() -> active.depart(NOW, "op-7", NOW))
        .hasMessage("SIMSHU1 is ACTIVE and cannot depart");
    assertThatThrownBy(() -> planned.arrive(NOW, "op-7", NOW))
        .hasMessage("SIMSHU1 is PLANNED and cannot arrive");

    OffshoreFlight cancelled = planned.cancel("op-7", NOW);
    assertThat(cancelled.status()).isEqualTo(Status.CANCELLED);
    for (OffshoreFlight closed : List.of(cancelled, active.arrive(NOW, "op-7", NOW))) {
      assertThatThrownBy(() -> closed.revise(closed.plan(), "op-7", NOW))
          .hasMessage("SIMSHU1 is closed and cannot be changed");
    }
  }

  @Test
  @DisplayName("After the take-off, a plan cannot turn into the plan of another aircraft")
  void activeFlightKeepsItsAircraft() {
    FlightPlan plan = plan(200, 12);
    OffshoreFlight active = OffshoreFlight.file(plan, "op-7", NOW).depart(NOW, "op-7", NOW);
    for (FlightPlan other :
        List.of(
            plan("SIMSHU2", DataProvenance.SIMULATED, PLANNED, ESBJERG, ROUTE, 200, 12),
            plan("SIMSHU1", DataProvenance.LIVE, PLANNED, ESBJERG, ROUTE, 200, 12),
            plan("SIMSHU1", DataProvenance.SIMULATED, NOW, ESBJERG, ROUTE, 200, 12))) {
      assertThatThrownBy(() -> active.revise(other, "op-7", NOW))
          .hasMessage("Callsign, source and departure cannot change after the take-off");
    }
  }

  @Test
  @DisplayName("Wrong times are refused, because later steps raise an alert when a time has passed")
  void wrongTimes() {
    OffshoreFlight planned = OffshoreFlight.file(plan(200, 12), "op-7", NOW);
    assertThatThrownBy(() -> planned.depart(NOW.plusSeconds(61), "op-7", NOW))
        .hasMessageContaining("in the future");
    assertThatThrownBy(() -> planned.depart(PLANNED.minusSeconds(3_601), "op-7", NOW))
        .hasMessageContaining("more than an hour before");
    OffshoreFlight active = planned.depart(NOW, "op-7", NOW);
    assertThatThrownBy(() -> active.arrive(NOW.minusSeconds(1), "op-7", NOW))
        .hasMessageContaining("before the take-off");

    for (String departure : List.of("2027-01-01T10:00:00Z", "2027-01-09T10:00:00Z")) {
      FlightPlan wrongDay =
          plan(
              "SIMSHU1",
              DataProvenance.SIMULATED,
              Instant.parse(departure),
              ESBJERG,
              ROUTE,
              null,
              null);
      assertThatThrownBy(() -> OffshoreFlight.file(wrongDay, "op-7", NOW))
          .hasMessageContaining("Check the date");
    }
  }

  @Test
  @DisplayName("The route has to end on the ground, and no helicopter is faster than 250 kt")
  void wrongRoutes() {
    assertRefused("needs a destination", 200);
    assertRefused("destination must be", 200, new RouteStop(DECK, 64), new RouteStop(POINT, 90));
    assertRefused("Halfway must be later than Deck-A", 200,
        new RouteStop(DECK, 64), new RouteStop(POINT, 64), new RouteStop(ESBJERG, 140));
    // 128 NM in 6 instead of 64 minutes.
    assertRefused("Deck-A is 128 NM from EKEB, but planned only 6 min later", 200,
        new RouteStop(DECK, 6));
    assertRefused("The fuel lasts 20 min, but the first landing at Deck-A is after 64 min", 20,
        new RouteStop(POINT, 32), new RouteStop(DECK, 64));
    assertRefused("1 to 1440 minutes", 0, new RouteStop(DECK, 64));
  }

  @Test
  void wrongNumbersNamesAndPlaces() {
    for (int people : new int[] {0, -1, 100}) {
      assertThatThrownBy(() -> plan(200, people)).hasMessageContaining("must be 1 to 99");
    }
    assertThatThrownBy(() -> place(Place.Kind.HELIDECK, "Deck-A", 4.8, 55.7))
        .hasMessageContaining("Check latitude and longitude");
    for (String name : Arrays.asList(null, " ", "Deck;A", "A".repeat(33))) {
      assertThatThrownBy(() -> place(Place.Kind.HELIDECK, name, 55.7, 4.8))
          .hasMessageContaining("needs a name");
    }
    for (String operator : Arrays.asList(null, " ", "x".repeat(65))) {
      assertThatThrownBy(() -> OffshoreFlight.file(plan(200, 12), operator, NOW))
          .hasMessageContaining("operator");
    }
    assertThatThrownBy(
            () ->
                plan("SIMSHU1", DataProvenance.REPLAY, PLANNED, ESBJERG, ROUTE, 200, 12))
        .hasMessageContaining("LIVE or SIMULATED");
  }

  private static void assertRefused(String message, int endurance, RouteStop... stops) {
    assertThatThrownBy(
            () ->
                plan(
                    "SIMSHU1",
                    DataProvenance.SIMULATED,
                    PLANNED,
                    ESBJERG,
                    List.of(stops),
                    endurance,
                    12))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining(message);
  }

  private static FlightPlan plan(Integer endurance, Integer people) {
    return plan(
        "SIMSHU1", DataProvenance.SIMULATED, PLANNED, ESBJERG, ROUTE, endurance, people);
  }

  private static FlightPlan plan(
      String callsign,
      DataProvenance provenance,
      Instant departure,
      Place from,
      List<RouteStop> stops,
      Integer endurance,
      Integer people) {
    return new FlightPlan(
        Callsign.of(callsign), provenance, departure, from, stops, endurance, people, null);
  }

  private static Place place(Place.Kind kind, String name, double latitude, double longitude) {
    return new Place(kind, name, Wgs84Position.of(latitude, longitude));
  }
}
