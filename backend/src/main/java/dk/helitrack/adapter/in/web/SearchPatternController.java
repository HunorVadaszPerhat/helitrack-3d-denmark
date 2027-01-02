package dk.helitrack.adapter.in.web;

import dk.helitrack.adapter.in.security.Clearance;
import dk.helitrack.application.offshore.OffshoreSearchService;
import dk.helitrack.application.offshore.OffshoreSearchService.PlannedPattern;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.offshore.FlightPlan;
import dk.helitrack.domain.offshore.SearchPattern;
import dk.helitrack.domain.offshore.SearchPattern.Leg;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.IntStream;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** How to fly over a search area (Sub-Task 3.5.5). */
@RestController
@RequestMapping("/api/v1/offshore-flights")
public class SearchPatternController {

  private final OffshoreSearchService service;
  private final Clock clock;

  public SearchPatternController(OffshoreSearchService service, Clock clock) {
    this.service = Objects.requireNonNull(service, "service must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public record SearchPointView(double latitude, double longitude) {

    static SearchPointView of(Wgs84Position position) {
      return new SearchPointView(
          Math.round(position.latitudeDegrees() * 1e5) / 1e5,
          Math.round(position.longitudeDegrees() * 1e5) / 1e5);
    }
  }

  public record SearchLegView(
      int number, int courseDegrees, int turnDegrees, double lengthNm, SearchPointView end) {

    static SearchLegView of(int number, Leg leg) {
      return new SearchLegView(
          number,
          (int) Math.round(leg.courseDegrees()) % 360,
          (int) Math.round(leg.turnDegrees()),
          hundredths(leg.lengthNm()),
          SearchPointView.of(leg.end()));
    }
  }

  /**
   * @param coversArea false if a part of the circle is out of reach
   * @param gpx the same pattern as a file. It is part of the answer because the area moves: a
   *     second question would have another answer
   */
  public record SearchPatternView(
      SearchPattern.Kind kind,
      Instant calculatedAt,
      Instant at,
      double trackSpacingNm,
      double knots,
      SearchPointView centre,
      double radiusNm,
      double reachNm,
      boolean coversArea,
      SearchPointView start,
      List<SearchLegView> legs,
      double lengthNm,
      int flightMinutes,
      int onSceneMinutes,
      double driftMeanwhileNm,
      String fileName,
      String gpx) {

    static SearchPatternView of(PlannedPattern planned, Instant now) {
      SearchPattern pattern = planned.pattern();
      List<Leg> legs = pattern.legs();
      FlightPlan plan = planned.area().flight().flight().plan();
      return new SearchPatternView(
          pattern.kind(),
          now,
          planned.circle().at(),
          pattern.trackSpacingNm(),
          planned.knots(),
          SearchPointView.of(planned.circle().centre()),
          Math.ceil(planned.circle().radiusNm() * 10) / 10,
          hundredths(pattern.reachNm()),
          pattern.reachNm() >= planned.circle().radiusNm(),
          SearchPointView.of(pattern.start()),
          IntStream.range(0, legs.size())
              .mapToObj(i -> SearchLegView.of(i + 1, legs.get(i)))
              .toList(),
          hundredths(pattern.lengthNm()),
          minutes(planned.flightTime()),
          minutes(planned.onScene()),
          hundredths(planned.driftMeanwhileNm()),
          String.join(
                  "-",
                  plan.callsign().value(),
                  SearchPatternGpx.text(pattern.kind()).replace(' ', '-'),
                  plan.provenance().name())
              + ".gpx",
          SearchPatternGpx.write(planned, now));
    }
  }

  @GetMapping("/{id}/search-pattern")
  public SearchPatternView pattern(
      @PathVariable UUID id,
      @RequestParam SearchPattern.Kind kind,
      @RequestParam int minutesAhead,
      @RequestParam double trackSpacingNm,
      @RequestParam double knots,
      Authentication user) {
    return SearchPatternView.of(
        service.pattern(
            Clearance.of(user),
            id,
            kind,
            Duration.ofMinutes(minutesAhead),
            trackSpacingNm,
            knots),
        clock.instant());
  }

  private static double hundredths(double value) {
    return Math.round(value * 100) / 100.0;
  }

  private static int minutes(Duration duration) {
    return (int) Math.ceil(duration.toMillis() / 60_000.0);
  }
}
