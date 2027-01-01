package dk.helitrack.adapter.in.web;

import dk.helitrack.application.offshore.OffshoreFlightException;
import dk.helitrack.application.offshore.OffshoreFlightService;
import dk.helitrack.application.traffic.ApiErrorCode;
import dk.helitrack.domain.altimetry.Aerodrome;
import dk.helitrack.domain.model.Callsign;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.obstacle.Utm32Projection;
import dk.helitrack.domain.offshore.FlightPlan;
import dk.helitrack.domain.offshore.OffshoreFlight;
import dk.helitrack.domain.offshore.Place;
import dk.helitrack.domain.offshore.RouteStop;
import dk.helitrack.domain.terrain.Helideck;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Plans, departures and arrivals of offshore flights (Sub-Task 3.5.1).
 *
 * <p>The number of people on board is a count. Names are not part of the contract, so the backend
 * drops them if somebody sends them ({@code HT-OFF-03}).
 */
@RestController
@RequestMapping("/api/v1/offshore-flights")
public class OffshoreFlightController {

  private final OffshoreFlightService service;
  private final List<FlightPlace> knownPlaces;

  public OffshoreFlightController(
      OffshoreFlightService service, @Value("${helitrack.terrain.helidecks}") String helidecks) {
    this.service = Objects.requireNonNull(service, "service must not be null");
    this.knownPlaces =
        Stream.concat(
                Aerodrome.DANISH.stream()
                    .map(
                        aerodrome ->
                            new FlightPlace(
                                Place.Kind.AERODROME,
                                aerodrome.icaoCode(),
                                aerodrome.latitudeDegrees(),
                                aerodrome.longitudeDegrees())),
                Helideck.parse(helidecks).stream().map(OffshoreFlightController::place))
            .toList();
  }

  public record FlightPlace(Place.Kind kind, String name, Double latitude, Double longitude) {}

  public record FlightStop(FlightPlace place, Integer minutesFromDeparture) {}

  public record FlightPlanRequest(
      String callsign,
      DataProvenance provenance,
      Instant plannedDeparture,
      FlightPlace departure,
      List<FlightStop> stops,
      Integer enduranceMinutes,
      Integer peopleOnBoard) {}

  public record FileFlightRequest(FlightPlanRequest plan, String operatorId) {}

  /** The version is the one on the operator's screen. */
  public record ReviseFlightRequest(int version, FlightPlanRequest plan, String operatorId) {}

  public record FlightTimeRequest(int version, Instant at, String operatorId) {}

  public record CancelFlightRequest(int version, String operatorId) {}

  public record FlightStopView(FlightPlace place, int minutesFromDeparture, Instant eta) {}

  public record OffshoreFlightView(
      UUID id,
      int version,
      OffshoreFlight.Status status,
      String callsign,
      DataProvenance provenance,
      Instant plannedDeparture,
      Instant departedAt,
      Instant closedAt,
      FlightPlace departure,
      List<FlightStopView> stops,
      Integer enduranceMinutes,
      Instant fuelUntil,
      Integer peopleOnBoard,
      Set<FlightPlan.Required> missing,
      String changedBy,
      Instant changedAt) {

    static OffshoreFlightView of(OffshoreFlight flight) {
      FlightPlan plan = flight.plan();
      return new OffshoreFlightView(
          flight.id(),
          flight.version(),
          flight.status(),
          plan.callsign().value(),
          plan.provenance(),
          plan.plannedDeparture(),
          flight.departedAt(),
          flight.closedAt(),
          place(plan.departure()),
          plan.stops().stream()
              .map(
                  stop ->
                      new FlightStopView(
                          place(stop.place()), stop.minutesFromDeparture(), flight.eta(stop)))
              .toList(),
          plan.enduranceMinutes(),
          flight.fuelUntil(),
          plan.peopleOnBoard(),
          plan.missing(),
          flight.changedBy(),
          flight.changedAt());
    }
  }

  @GetMapping
  public List<OffshoreFlightView> list() {
    return service.list().stream().map(OffshoreFlightView::of).toList();
  }

  /** Aerodromes, and the helidecks from the settings, so that nobody has to type positions. */
  @GetMapping("/places")
  public List<FlightPlace> places() {
    return knownPlaces;
  }

  @PostMapping
  public OffshoreFlightView file(@RequestBody FileFlightRequest request) {
    return OffshoreFlightView.of(service.file(plan(request.plan()), request.operatorId()));
  }

  @PostMapping("/{id}/revise")
  public OffshoreFlightView revise(
      @PathVariable UUID id, @RequestBody ReviseFlightRequest request) {
    return OffshoreFlightView.of(
        service.revise(id, request.version(), plan(request.plan()), request.operatorId()));
  }

  @PostMapping("/{id}/depart")
  public OffshoreFlightView depart(@PathVariable UUID id, @RequestBody FlightTimeRequest request) {
    return OffshoreFlightView.of(
        service.depart(id, request.version(), request.at(), request.operatorId()));
  }

  @PostMapping("/{id}/arrive")
  public OffshoreFlightView arrive(@PathVariable UUID id, @RequestBody FlightTimeRequest request) {
    return OffshoreFlightView.of(
        service.arrive(id, request.version(), request.at(), request.operatorId()));
  }

  @PostMapping("/{id}/cancel")
  public OffshoreFlightView cancel(
      @PathVariable UUID id, @RequestBody CancelFlightRequest request) {
    return OffshoreFlightView.of(service.cancel(id, request.version(), request.operatorId()));
  }

  private static FlightPlan plan(FlightPlanRequest request) {
    try {
      if (request == null) {
        throw new IllegalArgumentException("The plan is missing");
      }
      return new FlightPlan(
          request.callsign() == null ? null : Callsign.of(request.callsign()),
          request.provenance(),
          request.plannedDeparture(),
          place(request.departure()),
          request.stops() == null
              ? null
              : request.stops().stream().map(OffshoreFlightController::stop).toList(),
          request.enduranceMinutes(),
          request.peopleOnBoard());
    } catch (IllegalArgumentException ex) {
      throw new OffshoreFlightException(
          ApiErrorCode.HT_INVALID_FLIGHT_PLAN, ex.getMessage(), ex);
    }
  }

  private static RouteStop stop(FlightStop stop) {
    if (stop == null || stop.minutesFromDeparture() == null) {
      throw new IllegalArgumentException("Each stop needs its minutes from the departure");
    }
    return new RouteStop(place(stop.place()), stop.minutesFromDeparture());
  }

  private static Place place(FlightPlace place) {
    if (place == null) {
      return null;
    }
    return new Place(
        place.kind(),
        place.name(),
        place.latitude() == null || place.longitude() == null
            ? null
            : Wgs84Position.of(place.latitude(), place.longitude()));
  }

  private static FlightPlace place(Place place) {
    return new FlightPlace(
        place.kind(),
        place.name(),
        place.position().latitudeDegrees(),
        place.position().longitudeDegrees());
  }

  private static FlightPlace place(Helideck helideck) {
    Utm32Projection.Wgs84Point point =
        Utm32Projection.utm32ToWgs84(helideck.eastMetres(), helideck.northMetres());
    return new FlightPlace(
        Place.Kind.HELIDECK,
        helideck.name(),
        round(point.latitudeDegrees()),
        round(point.longitudeDegrees()));
  }

  /** To about a metre. The projection leaves a long tail of digits. */
  private static double round(double degrees) {
    return Math.round(degrees * 1e5) / 1e5;
  }
}
