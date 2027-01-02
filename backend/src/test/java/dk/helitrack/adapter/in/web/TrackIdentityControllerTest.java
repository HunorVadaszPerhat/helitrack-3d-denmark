package dk.helitrack.adapter.in.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dk.helitrack.application.traffic.FakeIdentityLog;
import dk.helitrack.application.traffic.IdentityService;
import dk.helitrack.application.traffic.InMemoryTrackStore;
import dk.helitrack.domain.airpicture.IdentityRules;
import dk.helitrack.domain.model.Callsign;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.ReportQuality;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.model.Wgs84Position;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class TrackIdentityControllerTest {

  private static final Instant NOW = Instant.parse("2027-01-01T10:00:00Z");
  private static final String SUSPECT =
      """
      {"icao24": "458801", "identity": "SUSPECT", "reason": "Ignores radio"}
      """;

  private final FakeIdentityLog log = new FakeIdentityLog();
  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    InMemoryTrackStore store = new InMemoryTrackStore(clock);
    store.upsert(
        new PositionReport(
            Icao24.of("458801"),
            NOW.minusSeconds(5),
            NOW,
            SurveillanceSource.simulated("helitrack-simulator"),
            Wgs84Position.of(55.5856, 12.1314),
            null,
            null,
            Callsign.of("SIMR44A"),
            null,
            null,
            null,
            null,
            ReportQuality.unknown(false)),
        null);
    mockMvc =
        MockMvcBuilders.standaloneSetup(
                new TrackIdentityController(
                    new IdentityService(store, new IdentityRules(Set.of()), log, clock)))
            .setControllerAdvice(new ApiProblemExceptionHandler())
            .defaultRequest(get("/").principal(() -> "op-7"))
            .build();
  }

  @Test
  @DisplayName("3.3.3: an operator sets an identity with a reason, releases it, and sees both changes")
  void setReleaseAndHistory() throws Exception {
    send("/1/identity", SUSPECT)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.identity").value("SUSPECT"))
        .andExpect(jsonPath("$.setBy").value("OPERATOR"))
        .andExpect(jsonPath("$.since").value("2027-01-01T10:00:00Z"));
    send(
            "/1/identity/release",
            "{\"icao24\": \"458801\", \"reason\": \"Answered\"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.identity").value("NEUTRAL"))
        .andExpect(jsonPath("$.setBy").value("RULE"));
    mockMvc
        .perform(get("/api/v1/tracks/1/identity/history"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(2))
        .andExpect(jsonPath("$[0].previous").value("UNKNOWN"))
        .andExpect(jsonPath("$[0].current.operatorId").value("op-7"))
        .andExpect(jsonPath("$[1].previous").value("SUSPECT"));
  }

  @Test
  void refusalsSayWhy() throws Exception {
    expectProblem(send("/1/identity", SUSPECT.replace("Ignores radio", " ")), 400, "HT_INVALID_IDENTITY_CHANGE");
    expectProblem(send("/1/identity", SUSPECT.replace("SUSPECT", "HOSTILE")), 400, "HT_INVALID_PARAMETER");
    expectProblem(send("/9/identity", SUSPECT), 404, "HT_TRACK_NOT_FOUND");
    expectProblem(send("/1/identity", SUSPECT.replace("458801", "458802")), 409, "HT_TRACK_CHANGED");
    log.down = true;
    expectProblem(send("/1/identity", SUSPECT), 503, "HT_IDENTITY_LOG_UNAVAILABLE");
  }

  private ResultActions send(String path, String json) throws Exception {
    return mockMvc.perform(
        post("/api/v1/tracks" + path).contentType(MediaType.APPLICATION_JSON).content(json));
  }

  private static void expectProblem(ResultActions result, int status, String code)
      throws Exception {
    result
        .andExpect(status().is(status))
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.errorCode").value(code));
  }
}
