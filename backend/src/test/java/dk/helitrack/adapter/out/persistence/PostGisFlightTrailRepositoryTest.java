package dk.helitrack.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.adapter.out.persistence.PostGisFlightTrailRepository.StoredTrailRow;
import dk.helitrack.application.surveillance.PositionReportBatchStore;
import dk.helitrack.domain.model.AltitudeReference;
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
import dk.helitrack.domain.trail.TrailSegment;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * PostGIS Testcontainers integration test for Sub-Task 2.2.2 ({@code HT-TRL-02}):
 * proves that a helicopter leg with a 5-minute coastal radio-horizon dropout is stored as two
 * separate 3D {@code geometry(LineStringZ, 4326)} rows in {@code flight_trail}, never bridging the
 * gap with a straight line.
 */
@Testcontainers
@SpringBootTest(properties = {"spring.config.import="})
class PostGisFlightTrailRepositoryTest {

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
  }

  @Autowired private PositionReportBatchStore batchStore;
  @Autowired private PostGisFlightTrailRepository trailRepository;

  @Test
  @Tag("HT-TRL-02")
  @DisplayName(
      "HT-TRL-02: 5-minute offshore dropout stores two separate PostGIS LineStringZ segments")
  void fiveMinuteDropoutProducesTwoPostGisLineStringZSegments() {
    Icao24 aircraft = Icao24.of("458812");
    String sourceId = "sim-esbjerg-tyra-trail";
    Instant t0 = Instant.parse("2026-12-30T07:00:00Z");

    List<PositionReport> reports = new ArrayList<>();
    // Coastal leg: 10 points every 10 s (07:00:00 .. 07:01:30).
    for (int i = 0; i < 10; i++) {
      Instant ts = t0.plusSeconds(i * 10L);
      reports.add(makeReport(aircraft, sourceId, ts, 55.5259, 8.5534 - i * 0.02, 1500.0 + i * 20.0));
    }
    // 5-minute radio-horizon dropout (300 s > 120 s default maxGap).
    Instant platformPickup = t0.plusSeconds(90).plus(Duration.ofMinutes(5));
    // Platform leg: 10 points every 10 s (07:06:30 .. 07:08:00).
    for (int i = 0; i < 10; i++) {
      Instant ts = platformPickup.plusSeconds(i * 10L);
      reports.add(makeReport(aircraft, sourceId, ts, 55.7180, 4.9500 - i * 0.015, 1500.0 - i * 40.0));
    }

    batchStore.persistBatch(reports);

    List<TrailSegment> built =
        trailRepository.buildAndStoreTrails(
            aircraft, sourceId, t0.minusSeconds(10), platformPickup.plusSeconds(200));
    assertThat(built).hasSize(2);

    List<StoredTrailRow> stored =
        trailRepository.findStoredTrails(
            aircraft, t0.minusSeconds(10), platformPickup.plusSeconds(200));
    assertThat(stored).hasSize(2);

    StoredTrailRow coastalLeg = stored.get(0);
    StoredTrailRow platformLeg = stored.get(1);

    assertThat(coastalLeg.geometryType()).isEqualTo("ST_LineString");
    assertThat(coastalLeg.coordinateDimension()).isEqualTo(3);
    assertThat(coastalLeg.srid()).isEqualTo(4326);
    assertThat(coastalLeg.postGisPointCount()).isEqualTo(10);
    assertThat(coastalLeg.verticalReference()).isEqualTo(AltitudeReference.WGS84_ELLIPSOID);
    assertThat(coastalLeg.endedAt()).isEqualTo(t0.plusSeconds(90));

    assertThat(platformLeg.geometryType()).isEqualTo("ST_LineString");
    assertThat(platformLeg.coordinateDimension()).isEqualTo(3);
    assertThat(platformLeg.srid()).isEqualTo(4326);
    assertThat(platformLeg.postGisPointCount()).isEqualTo(10);
    assertThat(platformLeg.startedAt()).isEqualTo(platformPickup);

    // Confirm exact 5-minute gap between segments (never bridged).
    assertThat(Duration.between(coastalLeg.endedAt(), platformLeg.startedAt()))
        .isEqualTo(Duration.ofMinutes(5));
  }

  private static PositionReport makeReport(
      Icao24 aircraft, String sourceId, Instant ts, double lat, double lon, double altFt) {
    return new PositionReport(
        aircraft,
        ts,
        ts.plusMillis(150),
        SurveillanceSource.simulated(sourceId),
        new Wgs84Position(lat, lon),
        PressureAltitude.of(altFt, AltitudeUnit.FEET),
        GeometricAltitude.aboveEllipsoid(altFt + 120.0, AltitudeUnit.FEET),
        Callsign.of("SIMTYRA1"),
        Squawk.of("7000"),
        GroundSpeed.of(130.0, SpeedUnit.KNOTS),
        TrueTrack.ofDegrees(276.0),
        null,
        ReportQuality.of(8, 9, 3, false));
  }
}
