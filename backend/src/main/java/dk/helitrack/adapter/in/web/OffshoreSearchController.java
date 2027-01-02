package dk.helitrack.adapter.in.web;

import dk.helitrack.adapter.in.security.Clearance;
import dk.helitrack.application.offshore.OffshoreFlightException;
import dk.helitrack.application.offshore.OffshoreSearchService;
import dk.helitrack.application.offshore.OffshoreSearchService.FlownOn;
import dk.helitrack.application.offshore.OffshoreSearchService.HelicopterInRange;
import dk.helitrack.application.offshore.OffshoreSearchService.SearchArea;
import dk.helitrack.application.offshore.OffshoreSearchService.WindUsed;
import dk.helitrack.application.traffic.ApiErrorCode;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.offshore.LastPosition;
import dk.helitrack.domain.offshore.OffshoreFlight;
import dk.helitrack.domain.offshore.SearchConditions;
import dk.helitrack.domain.offshore.SearchObject;
import dk.helitrack.domain.offshore.SearchRules;
import dk.helitrack.domain.release.ReleaseLabel;
import java.security.Principal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Where to search for missing offshore flights (Sub-Task 3.5.4). */
@RestController
@RequestMapping("/api/v1/offshore-flights")
public class OffshoreSearchController {

  private final OffshoreSearchService service;
  private final Clock clock;

  public OffshoreSearchController(OffshoreSearchService service, Clock clock) {
    this.service = Objects.requireNonNull(service, "service must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public record LastPositionView(
      LastPosition.Source source,
      double latitude,
      double longitude,
      Instant at,
      long ageSeconds,
      String place,
      double errorNm) {}

  public record FlownOnView(double nauticalMiles, String towards, Instant until) {}

  /**
   * @param station null if an operator has entered the wind, like the last two
   */
  public record SearchWindView(
      double fromDegrees, double knots, String station, Instant observedAt, Boolean simulated) {}

  public record SearchCurrent(Double towardsDegrees, Double knots) {}

  public record SearchWind(Double fromDegrees, Double knots) {}

  public record SearchPosition(Double latitude, Double longitude, Instant at, Double errorNm) {}

  public record SearchConditionsView(
      int entry,
      SearchObject object,
      SearchWind wind,
      SearchCurrent current,
      SearchPosition position,
      String enteredBy,
      Instant enteredAt) {

    static SearchConditionsView of(SearchConditions entered) {
      if (entered == null) {
        return null;
      }
      SearchConditions.Wind wind = entered.wind();
      SearchConditions.Current current = entered.current();
      SearchConditions.Position position = entered.position();
      return new SearchConditionsView(
          entered.entry(),
          entered.object(),
          wind == null ? null : new SearchWind(wind.fromDegrees(), wind.knots()),
          current == null ? null : new SearchCurrent(current.towardsDegrees(), current.knots()),
          position == null
              ? null
              : new SearchPosition(
                  position.position().latitudeDegrees(),
                  position.position().longitudeDegrees(),
                  position.at(),
                  position.errorNm()),
          entered.enteredBy(),
          entered.enteredAt());
    }
  }

  /**
   * @param entry number of the entry on the operator's screen, 0 if there is none
   * @param wind null to take the wind from the weather station
   */
  public record SearchConditionsRequest(
      int entry,
      SearchObject object,
      SearchWind wind,
      SearchCurrent current,
      SearchPosition position) {}

  public record SearchDriftView(double towardsDegrees, double knots) {}

  public record SearchCircleView(
      int minutesAhead,
      Instant at,
      double latitude,
      double longitude,
      double radiusNm,
      double driftNm) {

    static SearchCircleView of(SearchRules.Circle circle, Instant now) {
      return new SearchCircleView(
          (int) Duration.between(now, circle.at()).toMinutes(),
          circle.at(),
          degrees(circle.centre().latitudeDegrees()),
          degrees(circle.centre().longitudeDegrees()),
          roundUp(circle.radiusNm()),
          hundredths(circle.driftNm()));
    }
  }

  public record HelicopterInRangeView(
      String callsign,
      String icao24,
      ReleaseLabel label,
      double nauticalMiles,
      int minutes,
      boolean onGround) {

    static HelicopterInRangeView of(HelicopterInRange each) {
      return new HelicopterInRangeView(
          each.callsign(),
          each.icao24(),
          each.label(),
          Math.round(each.nauticalMiles() * 10) / 10.0,
          (int) Math.ceil(each.flightTime().toSeconds() / 60.0),
          each.onGround());
    }
  }

  /**
   * @param label of the last position, and of the area that follows from it (Sub-Task 3.6.3)
   */
  public record SearchAreaView(
      UUID flightId,
      String callsign,
      DataProvenance provenance,
      int peopleOnBoard,
      ReleaseLabel label,
      LastPositionView lastPosition,
      FlownOnView flownOn,
      SearchObject object,
      SearchConditionsView conditions,
      SearchWindView wind,
      SearchDriftView drift,
      List<SearchCircleView> circles,
      List<HelicopterInRangeView> helicopters) {

    static SearchAreaView of(SearchArea area, Instant now) {
      LastPosition last = area.last();
      FlownOn flownOn = area.flownOn();
      WindUsed wind = area.wind();
      OffshoreFlight flight = area.flight().flight();
      return new SearchAreaView(
          flight.id(),
          flight.plan().callsign().value(),
          flight.plan().provenance(),
          flight.plan().peopleOnBoard(),
          area.label(),
          new LastPositionView(
              last.source(),
              degrees(last.position().latitudeDegrees()),
              degrees(last.position().longitudeDegrees()),
              last.at(),
              Math.max(0, Duration.between(last.at(), now).toSeconds()),
              last.place(),
              last.errorNm()),
          flownOn == null
              ? null
              : new FlownOnView(
                  Math.ceil(flownOn.nauticalMiles()), flownOn.towards(), flownOn.until()),
          area.object(),
          SearchConditionsView.of(area.conditions()),
          wind == null
              ? null
              : new SearchWindView(
                  wind.wind().fromDegrees(),
                  wind.wind().knots(),
                  wind.station() == null ? null : wind.station().stationName(),
                  wind.station() == null ? null : wind.station().observedAt(),
                  wind.station() == null ? null : wind.station().simulated()),
          area.drift() == null
              ? null
              : new SearchDriftView(
                  Math.round(area.drift().towardsDegrees()) % 360,
                  hundredths(area.drift().knots())),
          area.circles().stream().map(circle -> SearchCircleView.of(circle, now)).toList(),
          area.helicopters().stream().map(HelicopterInRangeView::of).toList());
    }
  }

  public record OffshoreSearchAreas(Instant evaluatedAt, List<SearchAreaView> areas) {}

  /** One area for each flight in an alerting phase. Empty if nobody is missing. */
  @GetMapping("/search-areas")
  public OffshoreSearchAreas areas(Authentication user) {
    OffshoreSearchService.Areas result = service.areas(Clearance.of(user));
    return new OffshoreSearchAreas(
        result.evaluatedAt(),
        result.areas().stream()
            .map(area -> SearchAreaView.of(area, result.evaluatedAt()))
            .toList());
  }

  /** What an operator knows better than the system. Replaces the last entry as a whole. */
  @PostMapping("/{id}/search")
  public SearchConditionsView enter(
      @PathVariable UUID id, @RequestBody SearchConditionsRequest request, Principal operator) {
    SearchConditions entered = conditions(request, operator.getName());
    service.enter(id, entered);
    return SearchConditionsView.of(entered);
  }

  private SearchConditions conditions(SearchConditionsRequest request, String operator) {
    try {
      SearchWind wind = request.wind();
      SearchCurrent current = request.current();
      SearchPosition position = request.position();
      return new SearchConditions(
          request.entry() + 1,
          request.object(),
          wind == null
              ? null
              : new SearchConditions.Wind(
                  required(wind.fromDegrees(), "wind direction"),
                  required(wind.knots(), "wind speed")),
          current == null
              ? null
              : new SearchConditions.Current(
                  required(current.towardsDegrees(), "direction of the current"),
                  required(current.knots(), "speed of the current")),
          position == null
              ? null
              : new SearchConditions.Position(
                  Wgs84Position.of(
                      required(position.latitude(), "latitude"),
                      required(position.longitude(), "longitude")),
                  position.at() == null ? null : position.at().truncatedTo(ChronoUnit.MICROS),
                  required(position.errorNm(), "position error")),
          operator,
          clock.instant().truncatedTo(ChronoUnit.MICROS));
    } catch (IllegalArgumentException ex) {
      throw new OffshoreFlightException(
          ApiErrorCode.HT_INVALID_FLIGHT_PLAN, ex.getMessage(), ex);
    }
  }

  private static double required(Double value, String what) {
    if (value == null) {
      throw new IllegalArgumentException("The " + what + " is missing");
    }
    return value;
  }

  /** To about a metre. */
  private static double degrees(double value) {
    return Math.round(value * 1e5) / 1e5;
  }

  private static double hundredths(double value) {
    return Math.round(value * 100) / 100.0;
  }

  /** A search area is never shown smaller than it is. */
  private static double roundUp(double nauticalMiles) {
    return Math.ceil(nauticalMiles * 10) / 10;
  }
}
