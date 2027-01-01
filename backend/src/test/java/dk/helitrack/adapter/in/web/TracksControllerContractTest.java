package dk.helitrack.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dk.helitrack.application.traffic.ApiErrorCode;
import dk.helitrack.application.traffic.FakeIdentityLog;
import dk.helitrack.application.traffic.InMemoryTrackStore;
import dk.helitrack.application.traffic.TrackQueryService;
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
import dk.helitrack.domain.model.Squawk;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.model.TrueTrack;
import dk.helitrack.domain.model.Wgs84Position;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Contract and performance tests for {@code GET /api/v1/tracks} (Sub-Task 1.5.1, HT-HMI-01,
 * HT-HMI-03): covers empty results, box/source/provenance/freshness filters, RFC 9457 Problem
 * Details with stable error codes for invalid boxes/parameters, and p95 <= 100 ms with 500 tracks.
 */
class TracksControllerContractTest {

  private static final Logger log = LoggerFactory.getLogger(TracksControllerContractTest.class);

  private static final Instant NOW = Instant.parse("2026-12-30T10:00:00Z");

  private InMemoryTrackStore store;
  private SimpleMeterRegistry meterRegistry;
  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    store = new InMemoryTrackStore();
    meterRegistry = new SimpleMeterRegistry();
    Clock fixedClock = Clock.fixed(NOW, ZoneOffset.UTC);
    TrackQueryService queryService = new TrackQueryService(store, FakeIdentityLog.serviceFor(store, fixedClock), fixedClock);
    TracksController controller = new TracksController(queryService, meterRegistry);
    mockMvc =
        MockMvcBuilders.standaloneSetup(controller)
            .setControllerAdvice(new ApiProblemExceptionHandler())
            .build();
  }

  @Test
  void emptyStoreReturnsEmptyListAndUtcEvaluatedAt() throws Exception {
    mockMvc
        .perform(get("/api/v1/tracks"))
        .andExpect(status().isOk())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.evaluatedAt").value("2026-12-30T10:00:00Z"))
        .andExpect(jsonPath("$.totalCount").value(0))
        .andExpect(jsonPath("$.tracks", hasSize(0)));
  }

  @Test
  void nonMatchingBoundingBoxReturnsEmptyList() throws Exception {
    seedThreeRepresentativeTracks();

    mockMvc
        .perform(
            get("/api/v1/tracks")
                .param("minLat", "62.0")
                .param("maxLat", "64.0")
                .param("minLon", "-20.0")
                .param("maxLon", "-15.0"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalCount").value(0))
        .andExpect(jsonPath("$.tracks", hasSize(0)));
  }

  @Test
  void boxSourceProvenanceAndFreshnessFiltersWorkIndependentlyAndCombined() throws Exception {
    seedThreeRepresentativeTracks();

    // 1. Unfiltered returns all 3 tracks with source, provenance, age, freshness, and UTC Z times.
    mockMvc
        .perform(get("/api/v1/tracks"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalCount").value(3))
        .andExpect(jsonPath("$.tracks[0].icao24").value("4581A2"))
        .andExpect(jsonPath("$.tracks[0].provenance").value("LIVE"))
        .andExpect(jsonPath("$.tracks[0].sourceId").value("opensky-live"))
        .andExpect(jsonPath("$.tracks[0].emergencySquawk").value(true))
        .andExpect(jsonPath("$.tracks[0].dataAgeSeconds").value(10))
        .andExpect(jsonPath("$.tracks[0].freshness").value("FRESH"))
        .andExpect(jsonPath("$.tracks[0].timeOfApplicability", endsWith("Z")))
        .andExpect(jsonPath("$.tracks[2].icao24").value("458803"))
        .andExpect(jsonPath("$.tracks[2].dataAgeSeconds").value(125))
        .andExpect(jsonPath("$.tracks[2].freshness").value("STALE"));

    // 2. Bounding box around Zealand excludes Esbjerg (458803).
    mockMvc
        .perform(
            get("/api/v1/tracks")
                .param("minLat", "55.4")
                .param("maxLat", "55.8")
                .param("minLon", "11.8")
                .param("maxLon", "13.0"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalCount").value(2));

    // 3. Provenance filter.
    mockMvc
        .perform(get("/api/v1/tracks").param("provenance", "simulated"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalCount").value(2))
        .andExpect(jsonPath("$.tracks[0].provenance").value("SIMULATED"))
        .andExpect(jsonPath("$.tracks[1].provenance").value("SIMULATED"));

    // 4. Source ID filter.
    mockMvc
        .perform(get("/api/v1/tracks").param("source", "opensky-live"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalCount").value(1))
        .andExpect(jsonPath("$.tracks[0].callsign").value("OYHTR1"));

    // 5. Freshness filter.
    mockMvc
        .perform(get("/api/v1/tracks").param("freshness", "STALE"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalCount").value(1))
        .andExpect(jsonPath("$.tracks[0].callsign").value("SIMSHU1"));

    // 6. Combined box + provenance + freshness filter.
    mockMvc
        .perform(
            get("/api/v1/tracks")
                .param("minLat", "55.4")
                .param("maxLat", "55.8")
                .param("minLon", "11.8")
                .param("maxLon", "13.0")
                .param("provenance", "SIMULATED")
                .param("freshness", "FRESH"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalCount").value(1))
        .andExpect(jsonPath("$.tracks[0].callsign").value("SIMR44A"));
  }

  @Test
  void invalidAndIncompleteBoxesReturnRfc9457ProblemDetailsWithStableErrorCodes() throws Exception {
    // Incomplete bounding box (missing minLon and maxLon).
    mockMvc
        .perform(get("/api/v1/tracks").param("minLat", "55.0").param("maxLat", "56.0"))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.title").value("Incomplete bounding box"))
        .andExpect(
            jsonPath("$.type").value("https://helitrack.dk/problems/incomplete-bounding-box"))
        .andExpect(jsonPath("$.instance").value("/api/v1/tracks"))
        .andExpect(
            jsonPath("$.errorCode").value(ApiErrorCode.HT_INCOMPLETE_BOUNDING_BOX.name()));

    // Inverted latitude bounds (minLat > maxLat).
    mockMvc
        .perform(
            get("/api/v1/tracks")
                .param("minLat", "57.0")
                .param("maxLat", "55.0")
                .param("minLon", "8.0")
                .param("maxLon", "15.0"))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.errorCode").value(ApiErrorCode.HT_INVALID_BOUNDING_BOX.name()));

    // Out-of-range longitude.
    mockMvc
        .perform(
            get("/api/v1/tracks")
                .param("minLat", "54.5")
                .param("maxLat", "57.8")
                .param("minLon", "-181.0")
                .param("maxLon", "15.0"))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.errorCode").value(ApiErrorCode.HT_INVALID_BOUNDING_BOX.name()));

    // Non-numeric coordinate parameter.
    mockMvc
        .perform(get("/api/v1/tracks").param("minLat", "not-a-number"))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.errorCode").value(ApiErrorCode.HT_INVALID_PARAMETER.name()));

    // Invalid provenance filter.
    mockMvc
        .perform(get("/api/v1/tracks").param("provenance", "RADAR"))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.errorCode").value(ApiErrorCode.HT_INVALID_PROVENANCE.name()));

    // Invalid freshness filter.
    mockMvc
        .perform(get("/api/v1/tracks").param("freshness", "ANCIENT"))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.errorCode").value(ApiErrorCode.HT_INVALID_FRESHNESS.name()));
  }

  @Test
  void p95LatencyWith500TracksIsAtMost100Milliseconds() throws Exception {
    AircraftClassification heli =
        new AircraftClassification(
            AircraftClass.HELICOPTER,
            ClassificationConfidence.HIGH,
            ClassificationReason.OPENSKY_CATEGORY_8_ONLY,
            "ADS-B emitter category 8 (Rotorcraft)",
            8,
            null);

    for (int i = 0; i < 500; i++) {
      String hex = String.format("45%04X", i + 1);
      double lat = 54.6 + (i % 30) * 0.1;
      double lon = 8.0 + (i / 30) * 0.4;
      SurveillanceSource src =
          (i % 2 == 0)
              ? SurveillanceSource.simulated("helitrack-simulator")
              : SurveillanceSource.live("opensky-live");
      long ageSec = (i % 10 == 0) ? 90L : 5L;
      PositionReport report =
          new PositionReport(
              Icao24.of(hex),
              NOW.minusSeconds(ageSec),
              NOW.minusSeconds(Math.max(0L, ageSec - 1L)),
              src,
              Wgs84Position.of(lat, lon),
              PressureAltitude.of(1_500.0, AltitudeUnit.FEET),
              GeometricAltitude.aboveEllipsoid(1_620.0, AltitudeUnit.FEET),
              Callsign.of(String.format("SIM%04d", i + 1)),
              Squawk.of("4311"),
              GroundSpeed.of(120.0, SpeedUnit.KNOTS),
              TrueTrack.ofDegrees(270.0),
              null,
              ReportQuality.unknown(false));
      store.upsert(report, heli);
    }
    assertThat(store.size()).isEqualTo(500);

    // Warm up JIT and Jackson serialization.
    for (int w = 0; w < 20; w++) {
      mockMvc
          .perform(
              get("/api/v1/tracks")
                  .param("minLat", "54.5")
                  .param("maxLat", "57.8")
                  .param("minLon", "7.8")
                  .param("maxLon", "15.3"))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.totalCount").value(500));
    }

    int iterations = 100;
    double[] latenciesMs = new double[iterations];
    for (int i = 0; i < iterations; i++) {
      long startNs = System.nanoTime();
      mockMvc
          .perform(
              get("/api/v1/tracks")
                  .param("minLat", "54.5")
                  .param("maxLat", "57.8")
                  .param("minLon", "7.8")
                  .param("maxLon", "15.3"))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.totalCount").value(500));
      latenciesMs[i] = (System.nanoTime() - startNs) / 1_000_000.0;
    }

    Arrays.sort(latenciesMs);
    double p50 = latenciesMs[iterations / 2];
    double p95 = latenciesMs[(int) Math.ceil(iterations * 0.95) - 1];
    double max = latenciesMs[iterations - 1];
    log.info(
        "GET /api/v1/tracks latency over {} runs with 500 tracks: p50={} ms, p95={} ms, max={} ms",
        iterations,
        String.format("%.2f", p50),
        String.format("%.2f", p95),
        String.format("%.2f", max));

    assertThat(p95).isLessThanOrEqualTo(100.0);
    assertThat(meterRegistry.timer(TracksController.METRIC_QUERY_DURATION).count())
        .isEqualTo(20L + iterations);
  }

  private void seedThreeRepresentativeTracks() {
    AircraftClassification heli =
        new AircraftClassification(
            AircraftClass.HELICOPTER,
            ClassificationConfidence.HIGH,
            ClassificationReason.OPENSKY_CATEGORY_8_ONLY,
            "ADS-B emitter category 8 (Rotorcraft)",
            8,
            null);

    // 1. Fresh simulated helicopter at Roskilde (EKRK).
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
        heli);

    // 2. Stale simulated helicopter at Esbjerg (EKEB), 125 s old.
    store.upsert(
        new PositionReport(
            Icao24.of("458803"),
            NOW.minusSeconds(125),
            NOW.minusSeconds(124),
            SurveillanceSource.simulated("helitrack-simulator"),
            Wgs84Position.of(55.5259, 8.5534),
            PressureAltitude.of(1_500.0, AltitudeUnit.FEET),
            GeometricAltitude.aboveEllipsoid(1_620.0, AltitudeUnit.FEET),
            Callsign.of("SIMSHU1"),
            Squawk.of("4311"),
            GroundSpeed.of(135.0, SpeedUnit.KNOTS),
            TrueTrack.ofDegrees(276.0),
            null,
            ReportQuality.unknown(false)),
        heli);

    // 3. Fresh live helicopter at Kastrup (EKCH) with emergency squawk 7700.
    store.upsert(
        new PositionReport(
            Icao24.of("4581A2"),
            NOW.minusSeconds(10),
            NOW.minusSeconds(9),
            SurveillanceSource.live("opensky-live"),
            Wgs84Position.of(55.6180, 12.6560),
            PressureAltitude.of(1_500.0, AltitudeUnit.FEET),
            GeometricAltitude.aboveEllipsoid(1_620.0, AltitudeUnit.FEET),
            Callsign.of("OYHTR1"),
            Squawk.of("7700"),
            GroundSpeed.of(120.0, SpeedUnit.KNOTS),
            TrueTrack.ofDegrees(275.0),
            null,
            ReportQuality.unknown(false)),
        heli);
  }
}
