package dk.helitrack.adapter.in.web;

import dk.helitrack.adapter.in.security.Clearance;
import dk.helitrack.application.offshore.OffshoreAlertingService;
import dk.helitrack.application.offshore.OffshoreFlightException;
import dk.helitrack.application.offshore.OffshoreFlightService;
import dk.helitrack.application.offshore.OffshoreProgressService;
import dk.helitrack.application.traffic.ApiErrorCode;
import dk.helitrack.domain.altimetry.Aerodrome;
import dk.helitrack.domain.model.Callsign;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.obstacle.Utm32Projection;
import dk.helitrack.domain.offshore.AlertingPhase;
import dk.helitrack.domain.offshore.AlertingRules;
import dk.helitrack.domain.offshore.FlightMonitor;
import dk.helitrack.domain.offshore.FlightPlan;
import dk.helitrack.domain.offshore.FlightReport;
import dk.helitrack.domain.offshore.OffshoreFlight;
import dk.helitrack.domain.offshore.Place;
import dk.helitrack.domain.offshore.Progress;
import dk.helitrack.domain.offshore.RouteStop;
import dk.helitrack.domain.terrain.Helideck;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Plans, departures, reports and arrivals of offshore flights (Feature 3.5).
 *
 * <p>The number of people on board is a count. Names are not part of the contract, so the backend
 * drops them if somebody sends them ({@code HT-OFF-03}).
 */
@RestController
@RequestMapping("/api/v1/offshore-flights")
public class OffshoreFlightController {

  private final OffshoreFlightService service;
  private final OffshoreProgressService progress;
  private final OffshoreAlertingService alerting;
  private final List<FlightPlace> knownPlaces;

  public OffshoreFlightController(
      OffshoreFlightService service,
      OffshoreProgressService progress,
      OffshoreAlertingService alerting,
      @Value("${helitrack.terrain.helidecks}") String helidecks) {
    this.service = Objects.requireNonNull(service, "service must not be null");
    this.progress = Objects.requireNonNull(progress, "progress must not be null");
    this.alerting = Objects.requireNonNull(alerting, "alerting must not be null");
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
      Integer peopleOnBoard,
      Integer cruiseKnots) {}

  public record FileFlightRequest(FlightPlanRequest plan) {}

  /** The version is the one on the operator's screen. */
  public record ReviseFlightRequest(int version, FlightPlanRequest plan) {}

  public record FlightTimeRequest(int version, Instant at) {}

  /**
   * @param stop number on the route, from 1; for POSITION and LANDING
   * @param nextEstimate for the next stop; null if the crew gave no new one
   */
  public record FlightReportRequest(
      int version,
      FlightReport.Kind kind,
      Instant at,
      Integer stop,
      Instant nextEstimate) {}

  public record CancelFlightRequest(int version) {}

  public record FlightStopView(
      FlightPlace place, int minutesFromDeparture, Instant eta, Instant reachedAt) {}

  /** The seconds come from the clock of the server. The one of the browser may be wrong. */
  public record ExpectedCallView(
      FlightMonitor.CallKind kind, int stop, Instant expectedAt, long secondsLeft) {}

  /**
   * @param code the international code, such as ALERFA
   * @param secondsLeft until it starts; negative if it has started
   */
  public record AlertingPhaseView(
      AlertingPhase phase,
      String code,
      AlertingRules.Cause cause,
      Instant startsAt,
      long secondsLeft) {

    static AlertingPhaseView of(AlertingRules.Start start, Instant now) {
      return start == null
          ? null
          : new AlertingPhaseView(
              start.phase(),
              start.phase().code(),
              start.cause(),
              start.since(),
              Duration.between(now, start.since()).toSeconds());
    }
  }

  /** A flight in an alerting phase, with what a rescue service asks first. */
  public record FlightInPhaseView(
      String alertId,
      boolean acknowledged,
      UUID flightId,
      String callsign,
      DataProvenance provenance,
      int peopleOnBoard,
      AlertingPhaseView phase,
      AlertingPhaseView nextPhase,
      FlightMonitor.CallKind expectedCall,
      String expectedPlace,
      Instant expectedAt) {

    static FlightInPhaseView of(OffshoreAlertingService.FlightInPhase each, Instant now) {
      return new FlightInPhaseView(
          each.alertId(),
          each.acknowledged(),
          each.flight().id(),
          each.flight().plan().callsign().value(),
          each.flight().plan().provenance(),
          each.flight().plan().peopleOnBoard(),
          AlertingPhaseView.of(each.assessment().current(), now),
          AlertingPhaseView.of(each.assessment().next(), now),
          each.call().kind(),
          each.flight().place(each.call().stop()).name(),
          each.call().at());
    }
  }

  public record OffshoreAlertingStatus(
      Instant evaluatedAt,
      boolean flightsCurrent,
      int activeFlights,
      List<FlightInPhaseView> inPhase) {}

  public record FlightProgressView(
      ExpectedCallView nextCall,
      AlertingPhaseView phase,
      AlertingPhaseView nextPhase,
      Instant lastReportAt,
      int reachedStops,
      boolean onDeck,
      boolean radarService,
      long delaySeconds,
      OffshoreProgressService.TrackCheck trackCheck,
      Instant trackEta,
      Long trackLaterSeconds,
      boolean newEstimateNeeded) {

    static FlightProgressView of(OffshoreFlight flight, OffshoreProgressService.View view) {
      if (view.nextCall() == null) {
        return null;
      }
      Progress progress = flight.progress();
      FlightMonitor.TrackEstimate track = view.trackEstimate();
      Instant now = view.nextCall().at().minus(view.untilCall());
      return new FlightProgressView(
          new ExpectedCallView(
              view.nextCall().kind(),
              view.nextCall().stop(),
              view.nextCall().at(),
              view.untilCall().toSeconds()),
          AlertingPhaseView.of(view.alerting().current(), now),
          AlertingPhaseView.of(view.alerting().next(), now),
          progress.lastReportAt(),
          progress.reached(),
          progress.onDeck(),
          progress.radarService(),
          progress.delay().toSeconds(),
          view.trackCheck(),
          track == null ? null : track.eta(),
          track == null ? null : track.later().toSeconds(),
          track != null && track.newEstimateNeeded());
    }
  }

  public record PointOfNoReturnView(
      FlightMonitor.ReturnState state, String returnTo, Instant at, Double nauticalMiles) {

    static PointOfNoReturnView of(FlightMonitor.PointOfNoReturn point) {
      return point == null
          ? null
          : new PointOfNoReturnView(
              point.state(),
              point.returnTo().name(),
              point.at(),
              point.nauticalMiles() == null ? null : Math.round(point.nauticalMiles() * 10) / 10.0);
    }
  }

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
      Integer cruiseKnots,
      FlightProgressView progress,
      PointOfNoReturnView pointOfNoReturn,
      Set<FlightPlan.Required> missing,
      String changedBy,
      Instant changedAt) {

    static OffshoreFlightView of(OffshoreFlight flight, OffshoreProgressService.View view) {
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
          IntStream.rangeClosed(1, plan.stops().size())
              .mapToObj(
                  number ->
                      new FlightStopView(
                          place(flight.place(number)),
                          plan.stops().get(number - 1).minutesFromDeparture(),
                          flight.eta(number),
                          flight.progress() == null
                              ? null
                              : flight.progress().reachedAt().get(number)))
              .toList(),
          plan.enduranceMinutes(),
          flight.fuelUntil(),
          plan.peopleOnBoard(),
          plan.cruiseKnots(),
          FlightProgressView.of(flight, view),
          PointOfNoReturnView.of(view.pointOfNoReturn()),
          plan.missing(),
          flight.changedBy(),
          flight.changedAt());
    }
  }

  @GetMapping
  public List<OffshoreFlightView> list(Authentication user) {
    return service.list().stream().map(flight -> view(flight, user)).toList();
  }

  /** Flights that are in an alerting phase, for every page (Sub-Task 3.5.3). */
  @GetMapping("/alerting")
  public OffshoreAlertingStatus alerting() {
    OffshoreAlertingService.AlertingStatus status = alerting.status();
    return new OffshoreAlertingStatus(
        status.evaluatedAt(),
        status.flightsCurrent(),
        status.activeFlights(),
        status.inPhase().stream()
            .map(each -> FlightInPhaseView.of(each, status.evaluatedAt()))
            .toList());
  }

  /** Aerodromes, and the helidecks from the settings, so that nobody has to type positions. */
  @GetMapping("/places")
  public List<FlightPlace> places() {
    return knownPlaces;
  }

  @PostMapping
  public OffshoreFlightView file(@RequestBody FileFlightRequest request, Authentication operator) {
    return view(service.file(plan(request.plan()), operator.getName()), operator);
  }

  @PostMapping("/{id}/revise")
  public OffshoreFlightView revise(
      @PathVariable UUID id, @RequestBody ReviseFlightRequest request, Authentication operator) {
    return view(
        service.revise(id, request.version(), plan(request.plan()), operator.getName()), operator);
  }

  @PostMapping("/{id}/depart")
  public OffshoreFlightView depart(
      @PathVariable UUID id, @RequestBody FlightTimeRequest request, Authentication operator) {
    return view(
        service.depart(id, request.version(), request.at(), operator.getName()), operator);
  }

  /** What the crew reported on the way (Sub-Task 3.5.2). */
  @PostMapping("/{id}/report")
  public OffshoreFlightView report(
      @PathVariable UUID id, @RequestBody FlightReportRequest request, Authentication operator) {
    return view(
        service.report(id, request.version(), report(request), operator.getName()), operator);
  }

  @PostMapping("/{id}/arrive")
  public OffshoreFlightView arrive(
      @PathVariable UUID id, @RequestBody FlightTimeRequest request, Authentication operator) {
    return view(
        service.arrive(id, request.version(), request.at(), operator.getName()), operator);
  }

  @PostMapping("/{id}/cancel")
  public OffshoreFlightView cancel(
      @PathVariable UUID id, @RequestBody CancelFlightRequest request, Authentication operator) {
    return view(service.cancel(id, request.version(), operator.getName()), operator);
  }

  private OffshoreFlightView view(OffshoreFlight flight, Authentication user) {
    return OffshoreFlightView.of(flight, progress.view(flight, Clearance.of(user)));
  }

  private static FlightReport report(FlightReportRequest request) {
    try {
      return new FlightReport(
          request.kind(), request.at(), request.stop(), request.nextEstimate());
    } catch (IllegalArgumentException ex) {
      throw new OffshoreFlightException(
          ApiErrorCode.HT_INVALID_FLIGHT_PLAN, ex.getMessage(), ex);
    }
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
          request.peopleOnBoard(),
          request.cruiseKnots());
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
