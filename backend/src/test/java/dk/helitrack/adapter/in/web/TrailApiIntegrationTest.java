package dk.helitrack.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.adapter.in.security.TestSignIn;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPInputStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * End-to-end HTTP + PostGIS integration test for Sub-Task 2.2.4:
 *
 * <ul>
 *   <li>Seeds a full 6-hour helicopter trail (4,320 positions at 5 s resolution, including a
 *       5-minute dropout and hover-climb) into PostgreSQL 17 + PostGIS 3.7.
 *   <li>Verifies real Tomcat HTTP gzip compression ({@code Content-Encoding: gzip}) for both {@code
 *       format=geojson} and {@code format=json}.
 *   <li>Asserts compressed 6-hour trail payload &lt;= 100 kB (102,400 bytes) and p95 latency &lt;=
 *       200 ms across 30 timed requests.
 * </ul>
 */
@Testcontainers
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = {"spring.config.import="})
class TrailApiIntegrationTest {

  private static final Logger log = LoggerFactory.getLogger(TrailApiIntegrationTest.class);

  private static final DockerImageName POSTGIS_IMAGE =
      DockerImageName.parse("postgis/postgis:17-3.7").asCompatibleSubstituteFor("postgres");

  @Container
  static final PostgreSQLContainer POSTGRES =
      new PostgreSQLContainer(POSTGIS_IMAGE)
          .withDatabaseName("helitrack")
          .withUsername("helitrack_owner")
          .withPassword("testcontainers-ephemeral-only");

  @DynamicPropertySource
  static void registerDataSourceProperties(DynamicPropertyRegistry registry) {
    registry.add(
        "spring.datasource.url",
        () -> POSTGRES.getJdbcUrl() + "&currentSchema=helitrack,public");
    registry.add("spring.datasource.username", POSTGRES::getUsername);
    registry.add("spring.datasource.password", POSTGRES::getPassword);
    registry.add("spring.flyway.user", POSTGRES::getUsername);
    registry.add("spring.flyway.password", POSTGRES::getPassword);
    registry.add("spring.flyway.create-schemas", () -> "true");
    TestSignIn.register(registry);
  }

  @LocalServerPort private int port;
  @Autowired private JdbcTemplate jdbcTemplate;

  @Test
  @DisplayName(
      "2.2.4: Compressed 6-hour helicopter trail is <= 100 kB with p95 <= 200 ms in GeoJSON and JSON")
  void sixHourTrailIsAtMost100KbAndP95AtMost200Ms() throws Exception {
    // 1. Seed 6 hours of 5-second helicopter surveillance (4,320 positions, 06:00Z..12:00Z)
    // with a 5-minute coastal dropout around 09:00Z (gap between index 2160 and 2220).
    jdbcTemplate.update(
        """
        INSERT INTO helitrack.surveillance_source (source_id, provenance)
        VALUES ('sim-6h-trail', 'SIMULATED')
        ON CONFLICT DO NOTHING
        """);
    jdbcTemplate.update(
        """
        INSERT INTO helitrack.aircraft (icao24, last_callsign)
        VALUES ('458820', 'SIM6HR')
        ON CONFLICT DO NOTHING
        """);
    jdbcTemplate.execute(
        """
        INSERT INTO helitrack.position_report (
          icao24, source_id, time_of_applicability, time_of_receipt,
          position, position_z_reference
        )
        SELECT
          '458820',
          'sim-6h-trail',
          TIMESTAMPTZ '2026-12-30T06:00:00Z' + (g * INTERVAL '5 seconds'),
          TIMESTAMPTZ '2026-12-30T06:00:01Z' + (g * INTERVAL '5 seconds'),
          ST_SetSRID(
            ST_MakePoint(
              8.55 - 3.6 * (g::DOUBLE PRECISION / 4320.0),
              55.52 + 0.16 * sin(3.14159265 * (g::DOUBLE PRECISION / 4320.0)),
              450.0 + 40.0 * sin(12.0 * 3.14159265 * (g::DOUBLE PRECISION / 4320.0))
            ),
            4326
          ),
          'WGS84_ELLIPSOID'
        FROM generate_series(0, 4319) AS g
        WHERE g < 2160 OR g >= 2220
        """);

    HttpClient client = HttpClient.newHttpClient();
    String from = Instant.parse("2026-12-30T06:00:00Z").toString();
    String to = Instant.parse("2026-12-30T12:00:00Z").toString();
    URI geoJsonUri =
        URI.create(
            String.format(
                "http://127.0.0.1:%d/api/v1/tracks/458820/trail?from=%s&to=%s&horizontalToleranceMetres=50&verticalToleranceFeet=50&format=geojson",
                port, from, to));
    URI compactJsonUri =
        URI.create(
            String.format(
                "http://127.0.0.1:%d/api/v1/tracks/458820/trail?from=%s&to=%s&format=json",
                port, from, to));

    // Warm up JVM + JDBC pool + Tomcat gzip pipeline.
    for (int i = 0; i < 3; i++) {
      HttpResponse<byte[]> warmup = sendGzipRequest(client, geoJsonUri);
      assertThat(warmup.statusCode()).isEqualTo(200);
    }

    // 2. Measure 30 timed compressed GeoJSON requests.
    long[] durationsMs = new long[30];
    int compressedGeoJsonBytes = 0;
    String decodedGeoJson = "";

    for (int i = 0; i < durationsMs.length; i++) {
      long start = System.nanoTime();
      HttpResponse<byte[]> response = sendGzipRequest(client, geoJsonUri);
      durationsMs[i] = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

      assertThat(response.statusCode()).isEqualTo(200);
      assertThat(response.headers().firstValue("content-encoding")).contains("gzip");
      assertThat(response.headers().firstValue("content-type"))
          .isPresent()
          .get()
          .asString()
          .contains("application/geo+json");
      compressedGeoJsonBytes = response.body().length;
      if (i == 0) {
        decodedGeoJson = gunzip(response.body());
      }
    }

    // 3. Also verify compact JSON format.
    HttpResponse<byte[]> jsonResp = sendGzipRequest(client, compactJsonUri);
    assertThat(jsonResp.statusCode()).isEqualTo(200);
    assertThat(jsonResp.headers().firstValue("content-encoding")).contains("gzip");
    int compressedJsonBytes = jsonResp.body().length;

    Arrays.sort(durationsMs);
    long p95Ms = durationsMs[(int) Math.ceil(0.95 * durationsMs.length) - 1];

    log.info(
        "2.2.4 6-hour Trail API: geojsonGzip={} B, jsonGzip={} B (budget <= 102400 B), p95={} ms (budget <= 200 ms)",
        compressedGeoJsonBytes,
        compressedJsonBytes,
        p95Ms);

    assertThat(compressedGeoJsonBytes)
        .as("Compressed 6-hour GeoJSON trail must be <= 100 kB")
        .isLessThanOrEqualTo(102_400);
    assertThat(compressedJsonBytes)
        .as("Compressed 6-hour compact JSON trail must be <= 100 kB")
        .isLessThanOrEqualTo(102_400);
    assertThat(p95Ms)
        .as("6-hour Trail API p95 latency must be <= 200 ms")
        .isLessThanOrEqualTo(200L);

    assertThat(decodedGeoJson)
        .contains("\"type\":\"FeatureCollection\"")
        .contains("\"segmentCount\":2")
        .contains("\"type\":\"LineString\"")
        .contains("\"verticalReference\":\"WGS84_ELLIPSOID\"");
  }

  private static HttpResponse<byte[]> sendGzipRequest(HttpClient client, URI uri) throws Exception {
    HttpRequest request =
        HttpRequest.newBuilder(uri)
            .header("Accept-Encoding", "gzip")
            .header("Authorization", "Bearer " + TestSignIn.token())
            .GET()
            .build();
    return client.send(request, HttpResponse.BodyHandlers.ofByteArray());
  }

  private static String gunzip(byte[] compressed) throws Exception {
    try (GZIPInputStream gis = new GZIPInputStream(new ByteArrayInputStream(compressed))) {
      return new String(gis.readAllBytes(), StandardCharsets.UTF_8);
    }
  }
}
