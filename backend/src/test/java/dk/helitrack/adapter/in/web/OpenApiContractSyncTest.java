package dk.helitrack.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dk.helitrack.adapter.in.security.EmergencyAccessController;
import dk.helitrack.adapter.in.opensky.FeedHealthState;
import dk.helitrack.adapter.in.opensky.OpenSkyFeedHealthMonitor;
import dk.helitrack.application.alert.AlertLifecycleService;
import dk.helitrack.application.interference.InterferenceService;
import dk.helitrack.application.offshore.FakeOffshoreFlightLog;
import dk.helitrack.application.offshore.OffshoreAlertingService;
import dk.helitrack.application.offshore.OffshoreFlightService;
import dk.helitrack.application.offshore.OffshoreProgressService;
import dk.helitrack.application.tactical.ExternalContact;
import dk.helitrack.application.tactical.ReleasePolicy;
import dk.helitrack.application.tactical.TacticalExchangeService;
import dk.helitrack.application.terrain.TerrainWarningService;
import dk.helitrack.application.traffic.ApiErrorCode;
import dk.helitrack.application.traffic.FakeIdentityLog;
import dk.helitrack.application.traffic.IdentityService;
import dk.helitrack.application.traffic.InMemoryTrackStore;
import dk.helitrack.application.traffic.TrackQueryService;
import dk.helitrack.domain.airpicture.Identity;
import dk.helitrack.domain.airpicture.TrackIdentity;
import dk.helitrack.domain.classification.AircraftClass;
import dk.helitrack.domain.classification.AircraftClassification;
import dk.helitrack.domain.classification.ClassificationConfidence;
import dk.helitrack.domain.classification.ClassificationReason;
import dk.helitrack.domain.interference.InterferenceArea;
import dk.helitrack.domain.model.AltitudeUnit;
import dk.helitrack.domain.model.Callsign;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.GeometricAltitude;
import dk.helitrack.domain.model.GroundSpeed;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.PressureAltitude;
import dk.helitrack.domain.model.ReportQuality;
import dk.helitrack.domain.model.SpeedUnit;
import dk.helitrack.domain.model.Squawk;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.model.TrackFreshness;
import dk.helitrack.domain.model.TrueTrack;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.offshore.AlertingPhase;
import dk.helitrack.domain.offshore.AlertingRules;
import dk.helitrack.domain.offshore.FlightMonitor;
import dk.helitrack.domain.offshore.FlightPlan;
import dk.helitrack.domain.offshore.FlightReport;
import dk.helitrack.domain.offshore.LastPosition;
import dk.helitrack.domain.offshore.MonitoringRules;
import dk.helitrack.domain.offshore.OffshoreFlight;
import dk.helitrack.domain.offshore.Place;
import dk.helitrack.domain.offshore.RouteStop;
import dk.helitrack.domain.offshore.SearchObject;
import dk.helitrack.domain.offshore.SearchPattern;
import dk.helitrack.domain.release.ReleaseLabel;
import dk.helitrack.domain.terrain.TerrainRule;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.yaml.snakeyaml.Yaml;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Keeps {@code docs/api/openapi.yaml} strictly synchronized with the live Spring MVC JSON
 * contracts (Sub-Task 1.5.2).
 *
 * <p>If any field on {@link TracksResponse}, {@link TrackView}, {@link
 * dk.helitrack.adapter.in.opensky.FeedHealthSnapshot}, or RFC 9457 {@code ProblemDetail} is
 * renamed, added, or removed in Java without updating the published OpenAPI contract, this test
 * fails the build immediately—before a broken payload can ever reach the operator screen.
 */
class OpenApiContractSyncTest {

  private static final Instant NOW = Instant.parse("2026-12-30T10:00:00Z");
  private static final JsonMapper JSON = JsonMapper.builder().build();

  private Map<String, Object> openApi;
  private MockMvc mockMvc;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() throws Exception {
    Path specPath = Path.of("..", "docs", "api", "openapi.yaml").normalize();
    assertThat(specPath).as("Published OpenAPI file must exist at docs/api/openapi.yaml").exists();
    try (InputStream in = Files.newInputStream(specPath)) {
      openApi = new Yaml().load(in);
    }

    InMemoryTrackStore store = new InMemoryTrackStore();
    store.upsert(
        new PositionReport(
            Icao24.of("458801"),
            NOW.minusSeconds(5),
            NOW.minusSeconds(4),
            SurveillanceSource.simulated("helitrack-simulator"),
            Wgs84Position.of(55.5856, 12.1314),
            PressureAltitude.of(1_200.0, AltitudeUnit.FEET),
            GeometricAltitude.aboveEllipsoid(1_320.0, AltitudeUnit.FEET),
            Callsign.of("SIMR44A"),
            Squawk.of("7000"),
            GroundSpeed.of(85.0, SpeedUnit.KNOTS),
            TrueTrack.ofDegrees(90.0),
            null,
            ReportQuality.unknown(false)),
        new AircraftClassification(
            AircraftClass.HELICOPTER,
            ClassificationConfidence.HIGH,
            ClassificationReason.OPENSKY_CATEGORY_8_ONLY,
            "Rotorcraft",
            8,
            null));

    Clock fixedClock = Clock.fixed(NOW, ZoneOffset.UTC);
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    TracksController tracksController =
        new TracksController(
            new TrackQueryService(
                store, FakeIdentityLog.serviceFor(store, fixedClock), fixedClock), registry);
    OpenSkyFeedHealthMonitor monitor =
        new OpenSkyFeedHealthMonitor("opensky-live", 3, Duration.ofSeconds(90), registry, fixedClock);
    FeedStatusController feedStatusController = new FeedStatusController(monitor);

    mockMvc =
        MockMvcBuilders.standaloneSetup(tracksController, feedStatusController)
            .setControllerAdvice(new ApiProblemExceptionHandler())
            .build();
  }

  @Test
  void interferenceEndpointPayloadMatchesPublishedOpenApiSchemasExactly() throws Exception {
    InMemoryTrackStore store = new InMemoryTrackStore();
    List<Instant> now = new ArrayList<>(List.of(NOW));
    Clock clock = mock(Clock.class);
    when(clock.instant()).thenAnswer(call -> now.getFirst());
    InterferenceService service = new InterferenceService(store, clock);
    for (int second = 0; second <= 30; second++) {
      now.set(0, NOW.plusSeconds(second));
      for (String address : List.of("458801", "458802")) {
        store.upsert(
            new PositionReport(
                Icao24.of(address),
                now.getFirst(),
                now.getFirst(),
                SurveillanceSource.simulated("helitrack-simulator"),
                Wgs84Position.of(55.1, 14.8),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                second < 5 ? ReportQuality.of(8, 9, 3, false) : ReportQuality.of(0, 0, 3, false)),
            null);
      }
      service.update();
    }
    String body =
        MockMvcBuilders.standaloneSetup(new InterferenceController(service))
            .build()
            .perform(get("/api/v1/interference"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();

    JsonNode root = JSON.readTree(body);
    assertThat(fieldNames(root)).isEqualTo(schemaPropertyNames("InterferenceResponse"));
    assertThat(root.path("areas")).hasSize(1);
    JsonNode area = root.path("areas").get(0);
    assertThat(fieldNames(area)).isEqualTo(schemaPropertyNames("InterferenceArea"));
    assertThat(area.path("suspicion").asString()).isEqualTo("JAMMING");
    assertThat(area.path("south").asDouble()).isEqualTo(55.0);
    assertThat(area.path("east").asDouble()).isEqualTo(15.0);
  }

  @Test
  void tacticalEndpointPayloadMatchesPublishedOpenApiSchemasExactly() throws Exception {
    Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    InMemoryTrackStore store = new InMemoryTrackStore(clock);
    store.upsert(
        new PositionReport(
            Icao24.of("458801"),
            NOW,
            NOW,
            SurveillanceSource.simulated("helitrack-simulator"),
            Wgs84Position.of(55.1, 14.8),
            null,
            null,
            Callsign.of("SIMR44A"),
            null,
            null,
            null,
            null,
            ReportQuality.unknown(false)),
        null);
    IdentityService identities = FakeIdentityLog.serviceFor(store, clock);
    identities.applyRules();
    TacticalExchangeService exchange =
        new TacticalExchangeService(
            new TrackQueryService(store, identities, clock),
            new ReleasePolicy(DataProvenance.SIMULATED, Set.of(Identity.NEUTRAL), Set.of()),
            true,
            clock);
    exchange.receive(
        new ExternalContact(
            "ANDROID-1",
            null,
            ExternalContact.Affiliation.FRIEND,
            DataProvenance.SIMULATED,
            Wgs84Position.of(55.07, 14.75),
            NOW.minusSeconds(4),
            NOW.plusSeconds(60)));

    String body =
        MockMvcBuilders.standaloneSetup(new TacticalExchangeController(exchange, clock))
            .build()
            .perform(get("/api/v1/tactical"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();

    JsonNode root = JSON.readTree(body);
    assertThat(fieldNames(root)).isEqualTo(schemaPropertyNames("TacticalExchangeStatus"));
    assertThat(root.path("releasedTracks")).hasSize(1);
    assertThat(fieldNames(root.path("releasedTracks").get(0)))
        .isEqualTo(schemaPropertyNames("ReleasedTrack"));
    JsonNode contact = root.path("contacts").get(0);
    assertThat(fieldNames(contact)).isEqualTo(schemaPropertyNames("ExternalContact"));
    assertThat(contact.path("ageSeconds").asInt()).isEqualTo(4);
  }

  @Test
  void tracksEndpointPayloadMatchesPublishedOpenApiSchemasExactly() throws Exception {
    String body =
        mockMvc
            .perform(get("/api/v1/tracks"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();

    JsonNode root = JSON.readTree(body);
    assertThat(fieldNames(root)).isEqualTo(schemaPropertyNames("TracksResponse"));
    assertThat(root.path("tracks")).hasSize(1);
    assertThat(fieldNames(root.path("tracks").get(0))).isEqualTo(schemaPropertyNames("TrackView"));
    assertThat(fieldNames(root.path("tracks").get(0).path("fused")))
        .isEqualTo(schemaPropertyNames("FusedPositionView"));
    assertThat(fieldNames(root.path("tracks").get(0).path("identity")))
        .isEqualTo(schemaPropertyNames("TrackIdentityView"));
  }

  @Test
  void problemDetailsErrorPayloadMatchesPublishedOpenApiSchemaExactly() throws Exception {
    String body =
        mockMvc
            .perform(get("/api/v1/tracks").param("minLat", "55.0"))
            .andExpect(status().isBadRequest())
            .andReturn()
            .getResponse()
            .getContentAsString();

    JsonNode root = JSON.readTree(body);
    assertThat(fieldNames(root)).isEqualTo(schemaPropertyNames("ProblemDetail"));
  }

  @Test
  void feedStatusEndpointPayloadMatchesPublishedOpenApiSchemaExactly() throws Exception {
    String body =
        mockMvc
            .perform(get("/api/v1/feeds/status"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();

    JsonNode root = JSON.readTree(body);
    assertThat(root).hasSize(1);
    assertThat(fieldNames(root.get(0))).isEqualTo(schemaPropertyNames("FeedHealthSnapshot"));
  }

  @Test
  void terrainWarningsPayloadMatchesPublishedOpenApiSchemasExactly() throws Exception {
    TerrainWarningService service = mock(TerrainWarningService.class);
    when(service.status(ReleaseLabel.OPEN))
        .thenReturn(
            new TerrainWarningService.Status(
                NOW,
                true,
                true,
                1,
                List.of(
                    new TerrainWarningService.GapView(
                        "458802",
                        null,
                        DataProvenance.SIMULATED,
                        ReleaseLabel.OPEN,
                        TerrainWarningService.Gap.NO_HEIGHT)),
                List.of(
                    new TerrainWarningService.Warning(
                        "ALT-1",
                        7,
                        "458801",
                        "SIMTWS1",
                        DataProvenance.SIMULATED,
                        ReleaseLabel.OPEN,
                        TerrainRule.Kind.TERRAIN,
                        TerrainRule.Level.WARNING,
                        TerrainWarningService.WarningState.ACTIVE,
                        "Ground of 492 ft ahead",
                        17.5,
                        NOW,
                        false))));
    String body =
        MockMvcBuilders.standaloneSetup(new TerrainWarningController(service))
            .build()
            .perform(get("/api/v1/terrain-warnings"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();

    JsonNode root = JSON.readTree(body);
    assertThat(fieldNames(root)).isEqualTo(schemaPropertyNames("TerrainWarningStatus"));
    assertThat(fieldNames(root.path("gaps").get(0)))
        .isEqualTo(schemaPropertyNames("TerrainWarningGap"));
    JsonNode warning = root.path("warnings").get(0);
    assertThat(fieldNames(warning)).isEqualTo(schemaPropertyNames("TerrainWarning"));
    assertThat(warning.path("secondsLeft").asDouble()).isEqualTo(17.5);
  }

  @Test
  void offshoreFlightPayloadsMatchPublishedOpenApiSchemasExactly() throws Exception {
    Instant[] now = {NOW};
    Clock clock = mock(Clock.class);
    when(clock.instant()).thenAnswer(call -> now[0]);
    FakeOffshoreFlightLog log = new FakeOffshoreFlightLog();
    FlightMonitor monitor = new FlightMonitor(MonitoringRules.DENMARK);
    OffshoreFlightService service = new OffshoreFlightService(log, monitor, clock);
    service.file(
        new FlightPlan(
            Callsign.of("SIMSHU1"),
            DataProvenance.SIMULATED,
            NOW,
            new Place(Place.Kind.AERODROME, "EKEB", Wgs84Position.of(55.5259, 8.5534)),
            List.of(
                new RouteStop(
                    new Place(Place.Kind.HELIDECK, "Deck-A", Wgs84Position.of(55.7, 4.8)), 64)),
            200,
            12,
            130),
        "op-7");
    service.depart(service.list().getFirst().id(), 1, NOW, "op-7");
    OffshoreProgressService progress =
        new OffshoreProgressService(
            new InMemoryTrackStore(clock), monitor, AlertingRules.DENMARK, clock);
    OffshoreAlertingService alerting =
        new OffshoreAlertingService(
            log, monitor, AlertingRules.DENMARK, new AlertLifecycleService(), clock);
    now[0] = NOW.plusSeconds(19 * 60); // Alert phase, and distress still to come
    alerting.synchronize();
    alerting.evaluate();
    MockMvc offshore =
        MockMvcBuilders.standaloneSetup(
                new OffshoreFlightController(service, progress, alerting, ""))
            .build();
    JsonNode alertingStatus =
        JSON.readTree(
            offshore
                .perform(get("/api/v1/offshore-flights/alerting"))
                .andReturn()
                .getResponse()
                .getContentAsString());
    assertThat(fieldNames(alertingStatus))
        .isEqualTo(schemaPropertyNames("OffshoreAlertingStatus"));
    JsonNode inPhase = alertingStatus.path("inPhase").get(0);
    assertThat(fieldNames(inPhase)).isEqualTo(schemaPropertyNames("FlightInPhaseView"));
    assertThat(fieldNames(inPhase.path("phase")))
        .isEqualTo(schemaPropertyNames("AlertingPhaseView"));
    assertThat(fieldNames(inPhase.path("nextPhase")))
        .isEqualTo(schemaPropertyNames("AlertingPhaseView"));
    String body =
        offshore
            .perform(get("/api/v1/offshore-flights"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();

    JsonNode flight = JSON.readTree(body).get(0);
    assertThat(fieldNames(flight)).isEqualTo(schemaPropertyNames("OffshoreFlightView"));
    JsonNode following = flight.path("progress");
    assertThat(fieldNames(following)).isEqualTo(schemaPropertyNames("FlightProgressView"));
    assertThat(fieldNames(following.path("nextCall")))
        .isEqualTo(schemaPropertyNames("ExpectedCallView"));
    assertThat(fieldNames(flight.path("pointOfNoReturn")))
        .isEqualTo(schemaPropertyNames("PointOfNoReturnView"));
    JsonNode stop = flight.path("stops").get(0);
    assertThat(fieldNames(stop)).isEqualTo(schemaPropertyNames("FlightStopView"));
    assertThat(fieldNames(stop.path("place"))).isEqualTo(schemaPropertyNames("FlightPlace"));
    for (Class<?> request :
        List.of(
            OffshoreFlightController.FlightPlanRequest.class,
            OffshoreFlightController.FlightStop.class,
            OffshoreFlightController.FileFlightRequest.class,
            OffshoreFlightController.ReviseFlightRequest.class,
            OffshoreFlightController.FlightTimeRequest.class,
            OffshoreFlightController.FlightReportRequest.class,
            OffshoreFlightController.CancelFlightRequest.class,
            OffshoreSearchController.SearchConditionsRequest.class)) {
      assertThat(
              Arrays.stream(request.getRecordComponents())
                  .map(component -> component.getName())
                  .collect(Collectors.toSet()))
          .as(request.getSimpleName())
          .isEqualTo(schemaPropertyNames(request.getSimpleName()));
    }
  }

  @Test
  void auditEmergencyAndSearchPayloadsMatchPublishedOpenApiSchemasExactly() {
    for (Class<?> payload :
        List.of(
            EmergencyAccessController.EmergencyAccessRequest.class,
            EmergencyAccessController.EmergencyReviewRequest.class,
            EmergencyAccessController.EmergencyNotice.class,
            EmergencyAccessController.EmergencyAccessView.class,
            EmergencyAccessController.EmergencyReviewView.class,
            AuditController.AuditRecordsView.class,
            AuditController.AuditRecordView.class,
            AuditController.AuditCheckView.class,
            AuditController.AuditCheckpointView.class,
            OffshoreSearchController.OffshoreSearchAreas.class,
            OffshoreSearchController.SearchAreaView.class,
            OffshoreSearchController.LastPositionView.class,
            OffshoreSearchController.FlownOnView.class,
            OffshoreSearchController.SearchWindView.class,
            OffshoreSearchController.SearchWind.class,
            OffshoreSearchController.SearchCurrent.class,
            OffshoreSearchController.SearchPosition.class,
            OffshoreSearchController.SearchConditionsView.class,
            OffshoreSearchController.SearchDriftView.class,
            OffshoreSearchController.SearchCircleView.class,
            OffshoreSearchController.HelicopterInRangeView.class,
            SearchPatternController.SearchPatternView.class,
            SearchPatternController.SearchLegView.class,
            SearchPatternController.SearchPointView.class,
            ShiftLogController.ShiftLogView.class,
            ShiftLogController.LogEntryView.class,
            ShiftLogController.HandoverView.class,
            ShiftLogController.ShiftNoteRequest.class,
            ShiftLogController.HandoverRequest.class)) {
      assertThat(
              Arrays.stream(payload.getRecordComponents())
                  .map(component -> component.getName())
                  .collect(Collectors.toSet()))
          .as(payload.getSimpleName())
          .isEqualTo(schemaPropertyNames(payload.getSimpleName()));
    }
  }

  @Test
  void openApiEnumsStaySynchronizedWithJavaDomainAndApiEnums() {
    assertEnumSync("SearchObject", SearchObject.values());
    assertEnumSync("SearchPatternKind", SearchPattern.Kind.values());
    assertEnumSync("LastPositionSource", LastPosition.Source.values());
    assertEnumSync("DataProvenance", DataProvenance.values());
    assertEnumSync("TrackFreshness", TrackFreshness.values());
    assertEnumSync("AircraftClass", AircraftClass.values());
    assertEnumSync("ClassificationConfidence", ClassificationConfidence.values());
    assertEnumSync("FeedHealthState", FeedHealthState.values());
    assertEnumSync("ApiErrorCode", ApiErrorCode.values());
    assertEnumSync("Identity", Identity.values());
    assertEnumSync("IdentitySetBy", TrackIdentity.SetBy.values());
    assertEnumSync("ClaimedAffiliation", ExternalContact.Affiliation.values());
    assertEnumSync("InterferenceSuspicion", InterferenceArea.Suspicion.values());
    assertEnumSync("TerrainWarningGapReason", TerrainWarningService.Gap.values());
    assertEnumSync("TerrainWarningKind", TerrainRule.Kind.values());
    assertEnumSync("TerrainWarningLevel", TerrainRule.Level.values());
    assertEnumSync("PlaceKind", Place.Kind.values());
    assertEnumSync("OffshoreFlightStatus", OffshoreFlight.Status.values());
    assertEnumSync("FlightRequirement", FlightPlan.Required.values());
    assertEnumSync("FlightReportKind", FlightReport.Kind.values());
    assertEnumSync("ExpectedCallKind", FlightMonitor.CallKind.values());
    assertEnumSync("AlertingPhase", AlertingPhase.values());
    assertEnumSync("AlertingCause", AlertingRules.Cause.values());
    assertEnumSync("TrackCheck", OffshoreProgressService.TrackCheck.values());
    assertEnumSync("ReturnState", FlightMonitor.ReturnState.values());
    assertEnumSync("TerrainWarningState", TerrainWarningService.WarningState.values());
  }

  @SuppressWarnings("unchecked")
  private Set<String> schemaPropertyNames(String schemaName) {
    Map<String, Object> components = (Map<String, Object>) openApi.get("components");
    Map<String, Object> schemas = (Map<String, Object>) components.get("schemas");
    Map<String, Object> schema = (Map<String, Object>) schemas.get(schemaName);
    Map<String, Object> properties = (Map<String, Object>) schema.get("properties");
    return properties.keySet();
  }

  @SuppressWarnings("unchecked")
  private void assertEnumSync(String schemaName, Enum<?>[] values) {
    Map<String, Object> components = (Map<String, Object>) openApi.get("components");
    Map<String, Object> schemas = (Map<String, Object>) components.get("schemas");
    Map<String, Object> schema = (Map<String, Object>) schemas.get(schemaName);
    List<String> openApiValues = (List<String>) schema.get("enum");
    List<String> javaValues = Arrays.stream(values).map(Enum::name).toList();
    assertThat(openApiValues)
        .as("OpenAPI enum '%s' must match Java enum", schemaName)
        .containsExactlyInAnyOrderElementsOf(javaValues);
  }

  private static Set<String> fieldNames(JsonNode node) {
    return node.propertyNames().stream().collect(Collectors.toSet());
  }
}
