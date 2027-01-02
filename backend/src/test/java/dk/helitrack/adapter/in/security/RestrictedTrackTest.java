package dk.helitrack.adapter.in.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import dk.helitrack.adapter.in.websocket.LiveAirspaceStompController;
import dk.helitrack.adapter.out.airspace.AirspaceDatasetLoader;
import dk.helitrack.application.airspace.AirspaceCatalogService;
import dk.helitrack.application.interference.InterferenceService;
import dk.helitrack.application.live.AirspaceRegion;
import dk.helitrack.application.live.LiveTrackMessages.LiveTrackItem;
import dk.helitrack.application.obstacle.HoistExceptionRegistry;
import dk.helitrack.application.obstacle.ObstacleCatalogService;
import dk.helitrack.application.obstacle.ObstacleClearanceService;
import dk.helitrack.application.offshore.OffshoreSearchService;
import dk.helitrack.application.terrain.TerrainWarningService;
import dk.helitrack.application.traffic.TrackStore;
import dk.helitrack.domain.airspace.AirspaceVolume;
import dk.helitrack.domain.airspace.ValidityWindow;
import dk.helitrack.domain.classification.AircraftClass;
import dk.helitrack.domain.classification.AircraftClassification;
import dk.helitrack.domain.classification.ClassificationConfidence;
import dk.helitrack.domain.classification.ClassificationReason;
import dk.helitrack.domain.model.AltitudeUnit;
import dk.helitrack.domain.model.Callsign;
import dk.helitrack.domain.model.GeometricAltitude;
import dk.helitrack.domain.model.GroundSpeed;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.PressureAltitude;
import dk.helitrack.domain.model.ReportQuality;
import dk.helitrack.domain.model.SpeedUnit;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.model.TrueTrack;
import dk.helitrack.domain.model.VerticalRate;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.obstacle.Utm32Projection;
import dk.helitrack.domain.release.ReleaseLabel;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

/**
 * An observer never receives a restricted track, not even as part of a count (Sub-Task 3.6.3).
 *
 * <p>It does not look for restricted aircraft in the answers, because then it would only find what
 * somebody has thought of. Instead it asks the running server everything that an observer can ask,
 * before and after restricted aircraft come, and the answers must be the same to the last byte. The
 * time stands still, so nothing else can change them.
 */
@TestPropertySource(
    properties = {
      "helitrack.labels.restricted-addresses=458806, 458807",
      "helitrack.tactical.enabled=true",
      "helitrack.tactical.port=0",
      "helitrack.tactical.release-identities=FRIEND,NEUTRAL,UNKNOWN,SUSPECT"
    })
class RestrictedTrackTest extends RunningServer {

  private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.SECONDS);

  @TestConfiguration
  static class TimeStandsStill {
    @Bean
    @Primary
    Clock stoppedClock() {
      return Clock.fixed(NOW, ZoneOffset.UTC);
    }
  }

  private static final SurveillanceSource SOURCE = SurveillanceSource.simulated("release-test");

  private static final AircraftClassification HELICOPTER =
      new AircraftClassification(
          AircraftClass.HELICOPTER,
          ClassificationConfidence.HIGH,
          ClassificationReason.TYPE_TABLE_ROTORCRAFT_CATEGORY_MISSING,
          "test",
          8,
          null);

  /** An aircraft at one second. They all fly to the west over the North Sea. */
  private record Aircraft(
      String address, String callsign, double latitude, double longitude, double feet, int sink) {}

  private static final Aircraft OPEN_ON_FLIGHT_1 =
      new Aircraft("458801", "SIMSHU1", 55.60, 7.30, 2_000, 0);
  private static final Aircraft OPEN_SINKING =
      new Aircraft("458802", "OPEN2", 55.70, 7.30, 500, 2_500);
  private static final Aircraft OPEN_LATER =
      new Aircraft("458803", "OPEN3", 55.20, 7.30, 2_000, 0);

  /** With the callsign of a flight that nobody else has seen. */
  private static final Aircraft RESTRICTED_ON_FLIGHT_2 =
      new Aircraft("458806", "SIMSHU2", 55.62, 7.20, 2_000, 0);

  /** Uses the callsign of the open one, has lost its integrity, too, and sinks into the sea. */
  private static final Aircraft RESTRICTED_SINKING =
      new Aircraft("458807", "SIMSHU1", 55.64, 7.25, 500, 2_500);

  @Autowired private TrackStore tracks;
  @Autowired private InterferenceService interference;
  @Autowired private TerrainWarningService terrain;
  @Autowired private OffshoreSearchService search;
  @Autowired private AirspaceCatalogService airspace;
  @Autowired private AirspaceDatasetLoader datasets;
  @Autowired private ObstacleCatalogService turbines;
  @Autowired private ObstacleClearanceService turbineIndex;
  @Autowired private HoistExceptionRegistry hoisting;
  @Autowired private LiveAirspaceStompController live;
  @Autowired private JdbcTemplate database;

  private final String observer = "Bearer " + TestSignIn.tokenFor("observer");
  private final String operator = "Bearer " + TestSignIn.tokenFor("operator");

  @Test
  @DisplayName("3.6.3, HT-SEC-01: REST answers an observer as if restricted tracks did not exist")
  void rest() throws Exception {
    String flight1 = flight("SIMSHU1");
    String flight2 = flight("SIMSHU2");
    List<AirspaceVolume> volumes = datasets.loadDefaultSyntheticDataset();
    List<AirspaceVolume> openVolumes =
        volumes.stream().filter(volume -> volume.label() == ReleaseLabel.OPEN).toList();
    assertThat(openVolumes).isNotEmpty().hasSizeLessThan(volumes.size());
    airspace.loadCycle(openVolumes);
    turbines.importSampleRegister();
    turbineIndex.refreshIndex();
    fly(OPEN_ON_FLIGHT_1, OPEN_SINKING);

    Map<String, Set<String>> questions = questions(flight1, flight2);
    assertThat(questions.keySet())
        .as("There is a new answer for observers. Ask for it here, too, with restricted data in it")
        .isEqualTo(
            AccessRules.ALL.stream()
                .filter(rule -> Role.OBSERVER.permissions().contains(rule.permission()))
                // Has no content in the answer. EmergencyAccessTest shows what changes by it.
                .filter(rule -> rule.permission() != Permission.USE_EMERGENCY_ACCESS)
                .map(
                    rule -> {
                      assertThat(rule.method()).isEqualTo(HttpMethod.GET);
                      return rule.path();
                    })
                .collect(Collectors.toSet()));

    // Two threads follow the flights, so it takes a moment.
    waitFor(
        () ->
            answer("/api/v1/offshore-flights/search-areas", observer).split("circles").length == 3
                && terrain.status(ReleaseLabel.OPEN).evaluatedAt() != null);
    Map<String, String> observerBefore = answers(questions, observer);
    Map<String, String> operatorBefore = answers(questions, operator);
    // So that "the same" below means something
    assertThat(observerBefore.get("/api/v1/tracks")).contains("458801", "458802");
    assertThat(observerBefore.get("/api/v1/terrain-warnings")).contains("458802", "OPEN2");
    assertThat(observerBefore.get("/api/v1/tactical")).contains("458801");
    assertThat(observerBefore.get("/api/v1/offshore-flights/search-areas")).contains("458802");

    // Now the restricted ones
    airspace.loadCycle(volumes);
    airspace.loadCycle(
        volumes.stream()
            .filter(volume -> volume.label() == ReleaseLabel.RESTRICTED)
            .map(RestrictedTrackTest::inLaterCycle)
            .toList());
    hoisting.approve(
        "458806",
        "570715000000001001",
        NOW.minusSeconds(60),
        NOW.plusSeconds(60),
        "sup-1",
        "Invented for this test");
    remember("458806");
    fly(RESTRICTED_ON_FLIGHT_2, RESTRICTED_SINKING);
    waitFor(
        () ->
            answer("/api/v1/offshore-flights/search-areas", operator).contains("\"458806\"")
                && !terrain.status(ReleaseLabel.RESTRICTED)
                    .equals(terrain.status(ReleaseLabel.OPEN)));

    Map<String, String> operatorAfter = answers(questions, operator);
    Map<String, String> observerAfter = answers(questions, observer);
    assertThat(observerAfter).isEqualTo(observerBefore);

    // Without this, the test would also pass if nobody saw the restricted ones.
    Set<String> changed =
        questions.entrySet().stream()
            .filter(
                question ->
                    question.getValue().stream()
                        .anyMatch(url -> !operatorAfter.get(url).equals(operatorBefore.get(url))))
            .map(Map.Entry::getKey)
            .collect(Collectors.toSet());
    assertThat(changed)
        .as("What an operator sees of them. The rest has nothing to do with aircraft or areas")
        .containsExactlyInAnyOrder(
            "/api/v1/tracks",
            "/api/v1/tracks/{icao24}/trail",
            "/api/v1/interference",
            "/api/v1/terrain-warnings",
            "/api/v1/airspace/volumes",
            "/api/v1/airspace/volumes/3d",
            "/api/v1/airspace/cycles",
            "/api/v1/obstacles/turbines/clearance/aircraft",
            "/api/v1/offshore-flights",
            "/api/v1/offshore-flights/search-areas",
            "/api/v1/offshore-flights/{id}/search-pattern");
    assertThat(changed)
        .as("Exactly these leave a trace in the audit trail (Sub-Task 3.6.4)")
        .containsExactlyInAnyOrderElementsOf(
            AccessRules.ALL.stream()
                .filter(rule -> rule.permission() == Permission.SEE_PICTURE)
                .filter(rule -> rule.trace() != AccessRules.Trace.NOTHING)
                .map(AccessRules.Rule::path)
                .toList());

    // A missing number would tell that there is something.
    fly(OPEN_LATER);
    List<Integer> numbers =
        JsonPath.read(answer("/api/v1/tracks", observer), "$.tracks[*].systemTrackNumber");
    assertThat(numbers).containsExactlyInAnyOrder(1, 2, 3);
  }

  @Test
  @DisplayName("3.6.3, HT-SEC-01: nor does the WebSocket, not even with a gap in the numbers")
  void webSocket() throws Exception {
    live.publishUpsert(item("458801", ReleaseLabel.OPEN));
    try (RawStomp observed = new RawStomp();
        RawStomp operated = new RawStomp()) {
      int open = subscribe(observed, observer, false);
      int all = subscribe(operated, operator, true);
      waitFor(() -> messages(observed).size() == open && messages(operated).size() == all);
      List<String> before = messages(observed);
      observed.received.clear();
      operated.received.clear();

      LiveTrackItem restricted = item("458806", ReleaseLabel.RESTRICTED);
      live.publishUpsert(restricted);
      live.publishUpsert(restricted);
      live.publishRemove(restricted.trackKey());
      live.publishUpsert(item("458802", ReleaseLabel.OPEN));

      int regions = AirspaceRegion.values().length;
      waitFor(
          () -> messages(operated).stream().filter(each -> each.contains("458802")).count() > 1);
      waitFor(() -> messages(observed).size() >= regionsAround(restricted));
      assertThat(messages(operated)).anyMatch(each -> each.contains("458806"));
      assertThat(messages(observed))
          .hasSize(regionsAround(restricted))
          .hasSizeLessThanOrEqualTo(regions)
          .allMatch(each -> each.contains("458802") && each.contains("\"sequence\":2,"));
      assertThat(String.join("", before)).contains("458801").doesNotContain("458806");

      // Who comes later learns nothing either.
      observed.received.clear();
      int again = subscribe(observed, null, false);
      waitFor(() -> messages(observed).size() == again);
      assertThat(String.join("", messages(observed)))
          .contains("458801", "458802", "\"sequence\":2,")
          .doesNotContain("458806")
          .doesNotContain("\"sequence\":3");
    }
  }

  /** Each endpoint with everything that is asked from it. */
  private static Map<String, Set<String>> questions(String flight1, String flight2) {
    String tracks = "/api/v1/tracks";
    String weather = "/api/v1/weather";
    String turbines = "/api/v1/obstacles/turbines";
    String flights = "/api/v1/offshore-flights";
    Utm32Projection.Wgs84Point turbine = Utm32Projection.utm32ToWgs84(426_520, 6_150_120);
    String near =
        "?lat=%s&lon=%s&altMslM=110"
            .formatted(turbine.latitudeDegrees(), turbine.longitudeDegrees());
    String trail = "/trail?from=" + NOW.minusSeconds(7_200) + "&to=" + NOW;
    String pattern =
        "/search-pattern?kind=EXPANDING_SQUARE&minutesAhead=30&trackSpacingNm=1&knots=90";
    Map<String, Set<String>> questions = new LinkedHashMap<>();
    questions.put(
        tracks,
        Set.of(
            tracks,
            tracks + "?minLat=55&maxLat=56&minLon=7&maxLon=8",
            tracks + "?source=release-test",
            tracks + "?provenance=SIMULATED&freshness=FRESH"));
    questions.put(
        tracks + "/{icao24}/trail",
        Set.of(
            tracks + "/458806" + trail,
            tracks + "/458806" + trail + "&format=json",
            tracks + "/458801" + trail));
    for (String path : List.of("/api/v1/interference", "/api/v1/tactical")) {
      questions.put(path, Set.of(path));
    }
    questions.put("/api/v1/terrain-warnings", Set.of("/api/v1/terrain-warnings"));
    questions.put("/api/v1/feeds/status", Set.of("/api/v1/feeds/status"));
    questions.put(weather + "/regions", Set.of(weather + "/regions"));
    questions.put(weather + "/regions/{regionId}", Set.of(weather + "/regions/denmark"));
    questions.put(
        weather + "/altimetry/correct",
        Set.of(weather + "/altimetry/correct?pressureAltitudeFt=1000"));
    questions.put(weather + "/geoid", Set.of(weather + "/geoid?lat=55&lon=8"));
    questions.put(weather + "/agl", Set.of(weather + "/agl?altitudeMslFt=900&lat=55&lon=8"));
    questions.put(
        "/api/v1/airspace/volumes",
        Set.of(
            "/api/v1/airspace/volumes",
            "/api/v1/airspace/volumes?at=" + NOW,
            "/api/v1/airspace/volumes?date=" + LATER));
    questions.put(
        "/api/v1/airspace/volumes/3d",
        Set.of(
            "/api/v1/airspace/volumes/3d",
            "/api/v1/airspace/volumes/3d?at=" + LATER + "T12:00:00Z",
            // Before the first cycle, and then it shows the dataset in the program.
            "/api/v1/airspace/volumes/3d?at=2026-01-01T12:00:00Z"));
    questions.put("/api/v1/airspace/cycles", Set.of("/api/v1/airspace/cycles"));
    questions.put(turbines, Set.of(turbines));
    questions.put(turbines + "/geometry", Set.of(turbines + "/geometry"));
    questions.put(turbines + "/clearance", Set.of(turbines + "/clearance" + near));
    questions.put(
        turbines + "/clearance/aircraft",
        Set.of(turbines + "/clearance/aircraft" + near + "&icao24=458806"));
    for (String path : List.of("", "/alerting", "/places", "/search-areas")) {
      questions.put(flights + path, Set.of(flights + path));
    }
    questions.put(
        flights + "/{id}/search-pattern",
        Set.of(
            flights + "/" + flight1 + pattern,
            flights + "/" + flight2 + pattern,
            flights + "/" + flight2 + pattern + "&format=gpx"));
    return questions;
  }

  private Map<String, String> answers(Map<String, Set<String>> questions, String user) {
    Map<String, String> answers = new LinkedHashMap<>();
    questions.values().forEach(urls -> urls.forEach(url -> answers.put(url, answer(url, user))));
    return answers;
  }

  private String answer(String url, String user) {
    try {
      HttpResponse<String> response = send(new Endpoint("GET", url), user);
      assertThat(response.statusCode()).as("%s: %s", url, response.body()).isEqualTo(200);
      return response.body();
    } catch (Exception ex) {
      throw new AssertionError(url, ex);
    }
  }

  private static final LocalDate LATER = LocalDate.of(2099, 1, 1);

  private static AirspaceVolume inLaterCycle(AirspaceVolume each) {
    return new AirspaceVolume(
        each.designator(),
        each.name(),
        each.type(),
        each.airspaceClass(),
        each.boundary(),
        each.lowerLimit(),
        each.upperLimit(),
        each.activity(),
        new ValidityWindow("2099-01", LATER, null),
        each.synthetic(),
        each.label());
  }

  /** The same 30 seconds for each of them. Then all have lost the integrity of their position. */
  private void fly(Aircraft... all) {
    for (int ago = 30; ago >= 0; ago--) {
      for (Aircraft each : all) {
        tracks.upsert(report(each, ago), HELICOPTER);
      }
      interference.update();
      terrain.update();
      search.observe();
    }
  }

  private static PositionReport report(Aircraft each, int ago) {
    double feet = each.feet + ago * each.sink / 60.0;
    return new PositionReport(
        Icao24.of(each.address),
        NOW.minusSeconds(ago),
        NOW,
        SOURCE,
        Wgs84Position.of(each.latitude, each.longitude + ago * 0.0009),
        PressureAltitude.of(feet, AltitudeUnit.FEET),
        GeometricAltitude.aboveEllipsoid(feet + 130, AltitudeUnit.FEET),
        Callsign.of(each.callsign),
        null,
        GroundSpeed.of(110, SpeedUnit.KNOTS),
        TrueTrack.ofDegrees(270),
        VerticalRate.ofFeetPerMinute(-each.sink),
        ago > 15 || each.address.equals("458802")
            ? new ReportQuality(8, 9, 3, false)
            : new ReportQuality(0, 0, 0, false));
  }

  /** In the database, for the trail. */
  private void remember(String address) {
    database.update(
        "INSERT INTO helitrack.surveillance_source (source_id, provenance)"
            + " VALUES ('release-test', 'SIMULATED') ON CONFLICT DO NOTHING");
    database.update(
        "INSERT INTO helitrack.aircraft (icao24) VALUES (?) ON CONFLICT DO NOTHING", address);
    database.update(
        """
        INSERT INTO helitrack.position_report (
          icao24, source_id, time_of_applicability, time_of_receipt, position, position_z_reference)
        SELECT ?, 'release-test', ?::timestamptz + g * INTERVAL '5 seconds',
          ?::timestamptz + g * INTERVAL '5 seconds',
          ST_SetSRID(ST_MakePoint(7 + g / 100.0, 55 + g * g / 1000.0, 300), 4326), 'WGS84_ELLIPSOID'
        FROM generate_series(0, 20) AS g
        """,
        address,
        NOW.minusSeconds(3_600).toString(),
        NOW.minusSeconds(3_600).toString());
  }

  /** It is missing: nobody has heard from it for 20 minutes. */
  private String flight(String callsign) throws Exception {
    String plan =
        """
        {"plan": {"callsign": "%s", "provenance": "SIMULATED", "plannedDeparture": "%s",
         "departure": {"kind": "AERODROME", "name": "EKEB", "latitude": 55.5259,
                       "longitude": 8.5534},
         "stops": [{"place": {"kind": "HELIDECK", "name": "Deck-A", "latitude": 55.7,
                              "longitude": 4.8}, "minutesFromDeparture": 64}],
         "enduranceMinutes": 200, "peopleOnBoard": 5}}
        """
            .formatted(callsign, NOW.minus(Duration.ofMinutes(20)));
    String flights = "/api/v1/offshore-flights";
    String id = JsonPath.read(post(flights, plan), "$.id");
    post(
        flights + "/" + id + "/depart",
        "{\"version\": 1, \"at\": \"%s\"}".formatted(NOW.minus(Duration.ofMinutes(20))));
    return id;
  }

  private String post(String path, String body) throws Exception {
    HttpResponse<String> response = send(new Endpoint("POST", path), operator, body);
    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    return response.body();
  }

  private static LiveTrackItem item(String address, ReleaseLabel label) {
    return new LiveTrackItem(
        address + ":release-test",
        address,
        "release-test",
        "SIMULATED",
        "SIM" + address,
        55.5,
        8.1,
        1_000.0,
        1_130.0,
        110.0,
        270.0,
        NOW,
        NOW,
        label);
  }

  private static int regionsAround(LiveTrackItem item) {
    return (int)
        Arrays.stream(AirspaceRegion.values())
            .filter(region -> region.contains(item.latitude(), item.longitude()))
            .count();
  }

  /**
   * @param authorization null if it is connected already
   * @return how many answers will come at once
   */
  private int subscribe(RawStomp stomp, String authorization, boolean restricted)
      throws InterruptedException {
    if (authorization != null) {
      stomp.connect(authorization);
      stomp.next("CONNECTED");
    }
    int answers = 0;
    // First the topics, so that nothing is lost between them and the snapshots.
    List<String> patterns =
        destinationPatterns().stream()
            .filter(pattern -> pattern.contains("/restricted.") == restricted)
            .sorted((one, other) -> other.compareTo(one))
            .toList();
    assertThat(patterns).hasSize(3);
    for (String pattern : patterns) {
      for (String destination : inEachRegion(pattern)) {
        stomp.subscribe(destination);
        answers += destination.startsWith("/app/") ? 1 : 0;
      }
    }
    return answers;
  }

  private static List<String> messages(RawStomp stomp) {
    synchronized (stomp.received) {
      return stomp.received.stream().filter(frame -> frame.startsWith("MESSAGE")).toList();
    }
  }

  private static void waitFor(BooleanSupplier condition) throws InterruptedException {
    for (int i = 0; i < 100; i++) {
      if (condition.getAsBoolean()) {
        return;
      }
      Thread.sleep(100);
    }
    throw new AssertionError("It has not happened within 10 seconds");
  }
}
