package dk.helitrack.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dk.helitrack.application.offshore.OffshoreAlertingService.FlightInPhase;
import dk.helitrack.application.offshore.OffshoreSearchService;
import dk.helitrack.application.offshore.OffshoreSearchService.Areas;
import dk.helitrack.application.offshore.OffshoreSearchService.FlownOn;
import dk.helitrack.application.offshore.OffshoreSearchService.HelicopterInRange;
import dk.helitrack.application.offshore.OffshoreSearchService.SearchArea;
import dk.helitrack.application.offshore.OffshoreSearchService.WindUsed;
import dk.helitrack.domain.model.Callsign;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.offshore.FlightPlan;
import dk.helitrack.domain.offshore.LastPosition;
import dk.helitrack.domain.offshore.OffshoreFlight;
import dk.helitrack.domain.offshore.Place;
import dk.helitrack.domain.offshore.RouteStop;
import dk.helitrack.domain.offshore.SearchConditions;
import dk.helitrack.domain.offshore.SearchObject;
import dk.helitrack.domain.offshore.SearchRules;
import dk.helitrack.domain.release.ReleaseLabel;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class OffshoreSearchControllerTest {

  private static final Instant NOW = Instant.parse("2027-01-02T10:20:00Z");
  private static final UUID ID = UUID.fromString("7d9c6a52-0000-4000-8000-000000000001");

  private final OffshoreSearchService service = mock(OffshoreSearchService.class);
  private final MockMvc mockMvc =
      MockMvcBuilders.standaloneSetup(
              new OffshoreSearchController(service, Clock.fixed(NOW, ZoneOffset.UTC)))
          .setControllerAdvice(new ApiProblemExceptionHandler())
          .defaultRequest(get("/").principal(new TestingAuthenticationToken("op-7", null)))
          .build();

  @Test
  void area() throws Exception {
    LastPosition last =
        new LastPosition(
            LastPosition.Source.TRACK,
            Wgs84Position.of(56.1234567, 7),
            NOW.minusSeconds(1_200),
            null,
            120.0,
            1.5);
    SearchArea area =
        new SearchArea(
            new FlightInPhase("a", false, flight(), null, null),
            ReleaseLabel.OPEN,
            last,
            new FlownOn(29.2, "EKEB", NOW.minusSeconds(300)),
            SearchObject.LIFE_RAFT,
            null,
            new WindUsed(new SearchConditions.Wind(270, 20), null),
            new SearchRules.Drift(359.7, 0.998, 1, 0.3),
            List.of(
                new SearchRules.Circle(NOW, Wgs84Position.of(56.2, 7.1), 1.7001, 0.3327),
                new SearchRules.Circle(
                    NOW.plusSeconds(600), Wgs84Position.of(56.2, 7.1), 1.75, 0.5)),
            List.of(
                new HelicopterInRange(
                    "FIRST", "458804", ReleaseLabel.OPEN, 16.52, Duration.ofSeconds(425), true)));
    when(service.areas(ReleaseLabel.OPEN)).thenReturn(new Areas(NOW, List.of(area)));
    mockMvc
        .perform(get("/api/v1/offshore-flights/search-areas"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.evaluatedAt").value("2027-01-02T10:20:00Z"))
        .andExpect(jsonPath("$.areas[0].callsign").value("SIMSHU1"))
        .andExpect(jsonPath("$.areas[0].lastPosition.latitude").value(56.12346))
        .andExpect(jsonPath("$.areas[0].lastPosition.ageSeconds").value(1_200))
        .andExpect(jsonPath("$.areas[0].flownOn.nauticalMiles").value(30))
        .andExpect(jsonPath("$.areas[0].wind.station").doesNotExist())
        .andExpect(jsonPath("$.areas[0].drift.towardsDegrees").value(0))
        // Never smaller than it is
        .andExpect(jsonPath("$.areas[0].circles[0].radiusNm").value(1.8))
        .andExpect(jsonPath("$.areas[0].circles[1].minutesAhead").value(10))
        .andExpect(jsonPath("$.areas[0].helicopters[0].minutes").value(8));
  }

  @Test
  void entry() throws Exception {
    enter(
            """
            {"entry": 2, "object": "PERSON_IN_WATER", "wind": {"fromDegrees": 180, "knots": 30},
             "current": {"towardsDegrees": 90, "knots": 1.5},
             "position": {"latitude": 56, "longitude": 7, "at": "2027-01-02T10:10:00Z",
                          "errorNm": 2}}
            """)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.entry").value(3))
        .andExpect(jsonPath("$.enteredBy").value("op-7"))
        .andExpect(jsonPath("$.position.errorNm").value(2));
    ArgumentCaptor<SearchConditions> stored = ArgumentCaptor.forClass(SearchConditions.class);
    verify(service).enter(eq(ID), stored.capture());
    assertThat(stored.getValue().wind()).isEqualTo(new SearchConditions.Wind(180, 30));
    assertThat(stored.getValue().current()).isEqualTo(new SearchConditions.Current(90, 1.5));
  }

  @Test
  void refusedInput() throws Exception {
    for (String[] each :
        new String[][] {
          {"\"object\": null", "search object"},
          {"\"object\": \"LIFE_RAFT\", \"wind\": {\"knots\": 3}", "wind direction is missing"},
          {"\"object\": \"LIFE_RAFT\", \"current\": {\"towardsDegrees\": 9, \"knots\": 50}", "10 knots"},
          {
            "\"object\": \"LIFE_RAFT\", \"position\": {\"latitude\": 95, \"longitude\": 7,"
                + " \"at\": \"2027-01-02T10:10:00Z\", \"errorNm\": 2}",
            "atitude"
          },
          {
            "\"object\": \"LIFE_RAFT\", \"position\": {\"latitude\": 55, \"longitude\": 7,"
                + " \"errorNm\": 2}",
            "place and a time"
          }
        }) {
      enter("{\"entry\": 0, " + each[0] + "}")
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.detail").value(containsString(each[1])));
    }
    verifyNoInteractions(service);
  }

  private ResultActions enter(String body) throws Exception {
    return mockMvc.perform(
        post("/api/v1/offshore-flights/" + ID + "/search")
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private static OffshoreFlight flight() {
    return OffshoreFlight.file(
        new FlightPlan(
            Callsign.of("SIMSHU1"),
            DataProvenance.SIMULATED,
            NOW,
            new Place(Place.Kind.HELIDECK, "Deck-A", Wgs84Position.of(56, 6)),
            List.of(
                new RouteStop(
                    new Place(Place.Kind.AERODROME, "EKEB", Wgs84Position.of(55.5259, 8.5534)),
                    45)),
            200,
            12,
            130),
        "op-7",
        NOW);
  }
}
