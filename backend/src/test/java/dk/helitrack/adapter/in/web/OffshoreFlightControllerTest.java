package dk.helitrack.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dk.helitrack.application.alert.AlertLifecycleService;
import dk.helitrack.application.offshore.FakeOffshoreFlightLog;
import dk.helitrack.application.offshore.OffshoreAlertingService;
import dk.helitrack.application.offshore.OffshoreFlightService;
import dk.helitrack.application.offshore.OffshoreProgressService;
import dk.helitrack.application.traffic.InMemoryTrackStore;
import dk.helitrack.domain.offshore.AlertingRules;
import dk.helitrack.domain.offshore.FlightMonitor;
import dk.helitrack.domain.offshore.MonitoringRules;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class OffshoreFlightControllerTest {

  private static final String PLAN =
      """
      {"callsign": "simshu1", "provenance": "SIMULATED", "plannedDeparture": "2027-01-02T10:30:00Z",
       "departure": {"kind": "AERODROME", "name": "EKEB", "latitude": 55.5259, "longitude": 8.5534},
       "stops": [
         {"place": {"kind": "HELIDECK", "name": "Deck-A", "latitude": 55.7, "longitude": 4.8},
          "minutesFromDeparture": 64}],
       "enduranceMinutes": 200, "peopleOnBoard": null}
      """;
  private static final String COMPLETE = PLAN.replace("null", "12");
  private static final String TIME =
      "{\"version\": %d, \"at\": \"2027-01-02T10:00:00Z\", \"operatorId\": \"op-7\"}";

  private final FakeOffshoreFlightLog log = new FakeOffshoreFlightLog();
  private final Clock clock = Clock.fixed(Instant.parse("2027-01-02T10:00:00Z"), ZoneOffset.UTC);
  private final FlightMonitor monitor = new FlightMonitor(MonitoringRules.DENMARK);
  private final OffshoreAlertingService alerting =
      new OffshoreAlertingService(
          log, monitor, AlertingRules.DENMARK, new AlertLifecycleService(), clock);
  private final MockMvc mockMvc =
      MockMvcBuilders.standaloneSetup(
              new OffshoreFlightController(
                  new OffshoreFlightService(log, monitor, clock),
                  new OffshoreProgressService(
                      new InMemoryTrackStore(clock), monitor, AlertingRules.DENMARK, clock),
                  alerting,
                  "SIM-DECK 56.00 7.70"))
          .setControllerAdvice(new ApiProblemExceptionHandler())
          .build();

  @Test
  @DisplayName("3.5.1: no number on board, no departure; then the whole flight")
  void wholeFlight() throws Exception {
    send("", file(PLAN))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.callsign").value("SIMSHU1"))
        .andExpect(jsonPath("$.status").value("PLANNED"))
        .andExpect(jsonPath("$.missing[0]").value("PEOPLE_ON_BOARD"))
        .andExpect(jsonPath("$.stops[0].eta").value("2027-01-02T11:34:00Z"));
    String flight = "/" + log.versions.getFirst().id();

    expectProblem(send(flight + "/depart", TIME.formatted(1)), 409, "HT_FLIGHT_STEP_REFUSED")
        .andExpect(
            jsonPath("$.detail")
                .value("SIMSHU1 cannot depart without the number of people on board"));

    send(
            flight + "/revise",
            "{\"version\": 1, \"operatorId\": \"op-7\", \"plan\": " + COMPLETE + "}")
        .andExpect(jsonPath("$.missing").isEmpty());
    send(flight + "/depart", TIME.formatted(2))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACTIVE"))
        .andExpect(jsonPath("$.stops[0].eta").value("2027-01-02T11:04:00Z"))
        .andExpect(jsonPath("$.fuelUntil").value("2027-01-02T13:20:00Z"));
    send(flight + "/arrive", TIME.formatted(3))
        .andExpect(jsonPath("$.status").value("ARRIVED"));
    mockMvc
        .perform(get("/api/v1/offshore-flights"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].version").value(4));
  }

  @Test
  @DisplayName("3.5.2: each answer says which call is expected next, and reports move it")
  void reports() throws Exception {
    send("", file(COMPLETE.replace("\"peopleOnBoard\"", "\"cruiseKnots\": 130, \"peopleOnBoard\"")))
        .andExpect(jsonPath("$.progress").isEmpty())
        .andExpect(jsonPath("$.pointOfNoReturn.returnTo").value("EKEB"));
    String flight = "/" + log.versions.getFirst().id();
    send(flight + "/depart", TIME.formatted(1).replace("10:00", "09:30"))
        .andExpect(jsonPath("$.progress.nextCall.kind").value("OPERATIONS_NORMAL"))
        .andExpect(jsonPath("$.progress.nextCall.expectedAt").value("2027-01-02T09:45:00Z"))
        .andExpect(jsonPath("$.progress.nextCall.secondsLeft").value(-900))
        .andExpect(jsonPath("$.progress.trackCheck").value("NO_TRACK"));

    String report =
        "{\"version\": 2, \"at\": \"2027-01-02T10:00:00Z\", \"operatorId\": \"op-7\", \"kind\": ";
    send(flight + "/report", report + "\"OPERATIONS_NORMAL\"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.version").value(3))
        .andExpect(jsonPath("$.progress.nextCall.secondsLeft").value(900));

    report = report.replace("2,", "3,");
    expectProblem(send(flight + "/report", report + "\"HELLO\"}"), 400, "HT_INVALID_PARAMETER");
    expectProblem(send(flight + "/report", report + "null}"), 400, "HT_INVALID_FLIGHT_PLAN");
    expectProblem(
        send(flight + "/report", report + "\"LANDING\", \"stop\": 1}"),
        400,
        "HT_INVALID_FLIGHT_PLAN");
    expectProblem(
        send(flight + "/report", report + "\"TAKE_OFF\"}"), 409, "HT_FLIGHT_STEP_REFUSED");
  }

  @Test
  @DisplayName("3.5.3: the alerting status says who is missing, how many, and since when")
  void alerting() throws Exception {
    mockMvc
        .perform(get("/api/v1/offshore-flights/alerting"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.evaluatedAt").isEmpty())
        .andExpect(jsonPath("$.flightsCurrent").value(false));
    send("", file(COMPLETE));
    String flight = "/" + log.versions.getFirst().id();
    // Expected at 09:45, so 15 minutes overdue
    send(flight + "/depart", TIME.formatted(1).replace("10:00", "09:30"))
        .andExpect(jsonPath("$.progress.phase.phase").value("DISTRESS"))
        .andExpect(jsonPath("$.progress.nextPhase").isEmpty());
    alerting.synchronize();
    alerting.evaluate();
    mockMvc
        .perform(get("/api/v1/offshore-flights/alerting"))
        .andExpect(jsonPath("$.flightsCurrent").value(true))
        .andExpect(jsonPath("$.activeFlights").value(1))
        .andExpect(jsonPath("$.inPhase[0].callsign").value("SIMSHU1"))
        .andExpect(jsonPath("$.inPhase[0].provenance").value("SIMULATED"))
        .andExpect(jsonPath("$.inPhase[0].peopleOnBoard").value(12))
        .andExpect(jsonPath("$.inPhase[0].phase.code").value("DETRESFA"))
        .andExpect(jsonPath("$.inPhase[0].phase.startsAt").value("2027-01-02T09:55:00Z"))
        .andExpect(jsonPath("$.inPhase[0].phase.secondsLeft").value(-300))
        .andExpect(jsonPath("$.inPhase[0].expectedPlace").value("Deck-A"))
        .andExpect(jsonPath("$.inPhase[0].acknowledged").value(false));
  }

  @Test
  @DisplayName("HT-OFF-03: names that somebody sends all the same are neither stored nor returned")
  void namesAreDropped() throws Exception {
    String withNames =
        COMPLETE.replace(
            "\"peopleOnBoard\"", "\"passengers\": [\"Ada Example\"], \"peopleOnBoard\"");
    String answer =
        send("", file(withNames))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(answer).contains("\"peopleOnBoard\":12").doesNotContain("Example");
    assertThat(log.versions.toString()).doesNotContain("Example");
  }

  @Test
  void refusalsSayWhy() throws Exception {
    expectProblem(send("", "{\"operatorId\": \"op-7\"}"), 400, "HT_INVALID_FLIGHT_PLAN");
    expectProblem(send("", file(PLAN.replace("55.7,", "null,"))), 400, "HT_INVALID_FLIGHT_PLAN")
        .andExpect(jsonPath("$.detail").value("Deck-A needs a position"));
    expectProblem(send("", file(PLAN.replace("64", "null"))), 400, "HT_INVALID_FLIGHT_PLAN");
    expectProblem(send("", file(PLAN.replace("64", "6"))), 400, "HT_INVALID_FLIGHT_PLAN")
        .andExpect(jsonPath("$.detail", containsString("128 NM from EKEB")));
    expectProblem(send("", file(PLAN.replace("simshu1", "S-1"))), 400, "HT_INVALID_FLIGHT_PLAN");
    expectProblem(send("", file(PLAN.replace("HELIDECK", "SHIP"))), 400, "HT_INVALID_PARAMETER");
    expectProblem(send("/not-an-id/arrive", TIME.formatted(1)), 400, "HT_INVALID_PARAMETER");
    expectProblem(
        send("/00000000-0000-0000-0000-000000000000/arrive", TIME.formatted(1)),
        404,
        "HT_FLIGHT_NOT_FOUND");
    send("", file(PLAN));
    String cancel = "/" + log.versions.getFirst().id() + "/cancel";
    expectProblem(
        send(cancel, "{\"version\": 7, \"operatorId\": \"op-7\"}"), 409, "HT_FLIGHT_CHANGED");
    send(cancel, "{\"version\": 1, \"operatorId\": \"op-7\"}")
        .andExpect(jsonPath("$.status").value("CANCELLED"));
    log.down = true;
    expectProblem(send("", file(PLAN)), 503, "HT_FLIGHT_LOG_UNAVAILABLE");
  }

  @Test
  @DisplayName("The known places are the aerodromes and the helidecks from the settings")
  void places() throws Exception {
    mockMvc
        .perform(get("/api/v1/offshore-flights/places"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[?(@.name == 'EKEB')].kind").value("AERODROME"))
        .andExpect(jsonPath("$[?(@.name == 'SIM-DECK')].kind").value("HELIDECK"))
        .andExpect(jsonPath("$[?(@.name == 'SIM-DECK')].latitude").value(56.0))
        .andExpect(jsonPath("$[?(@.name == 'SIM-DECK')].longitude").value(7.7));
  }

  private static String file(String plan) {
    return "{\"operatorId\": \"op-7\", \"plan\": " + plan + "}";
  }

  private ResultActions send(String path, String json) throws Exception {
    return mockMvc.perform(
        post("/api/v1/offshore-flights" + path)
            .contentType(MediaType.APPLICATION_JSON)
            .content(json));
  }

  private static ResultActions expectProblem(ResultActions result, int status, String code)
      throws Exception {
    return result
        .andExpect(status().is(status))
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.errorCode").value(code));
  }
}
