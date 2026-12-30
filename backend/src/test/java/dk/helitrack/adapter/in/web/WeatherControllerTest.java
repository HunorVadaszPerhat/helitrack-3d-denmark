package dk.helitrack.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import dk.helitrack.adapter.out.weather.LocalWeatherStandInAdapter;
import dk.helitrack.adapter.out.weather.WeatherProperties;
import dk.helitrack.application.altimetry.RegionalAltimetryService;
import dk.helitrack.application.live.AirspaceRegion;
import dk.helitrack.application.weather.WeatherCatalogService;
import dk.helitrack.domain.altimetry.AltimetryCorrection;
import dk.helitrack.domain.altimetry.CoarseDanishTerrainService;
import dk.helitrack.domain.altimetry.DanishGeoidService;
import dk.helitrack.domain.altimetry.GeoidModelId;
import dk.helitrack.domain.altimetry.GeoidUndulation;
import dk.helitrack.domain.altimetry.HeightAboveGround;
import dk.helitrack.domain.model.AltitudeReference;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * Verifies {@link WeatherController} exposes current pressure, age, station, DMI attribution, ISA
 * pressure-to-MSL altimetry correction, DVR90/EGM2008 geoid undulation, and coarse-terrain height
 * above ground (Sub-Tasks 2.4.1–2.4.4).
 */
class WeatherControllerTest {

  private static final Instant NOW = Instant.parse("2026-12-30T16:00:00Z");

  @Test
  void returnsAllRegionsWithPressureAgeStationAndDmiCredit() {
    WeatherProperties props = new WeatherProperties();
    props.setLocalQnhHpa(990.0);
    Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    WeatherCatalogService catalog =
        new WeatherCatalogService(new LocalWeatherStandInAdapter(props, clock), clock);
    RegionalAltimetryService altimetry = new RegionalAltimetryService(catalog, clock);
    DanishGeoidService geoid = new DanishGeoidService();
    CoarseDanishTerrainService terrain = new CoarseDanishTerrainService();
    WeatherController controller = new WeatherController(catalog, altimetry, geoid, terrain, clock);

    WeatherController.RegionalWeatherResponse response = controller.allRegions();
    assertThat(response.attribution()).contains("Danish Meteorological Institute (DMI)");
    assertThat(response.attribution()).contains("CC BY 4.0");
    assertThat(response.regions()).hasSize(AirspaceRegion.values().length);
    assertThat(response.regions())
        .allSatisfy(
            r -> {
              assertThat(r.pressureHpa()).isBetween(980.0, 1000.0);
              assertThat(r.ageSeconds()).isEqualTo(120L);
              assertThat(r.stationId()).isNotBlank();
              assertThat(r.stationName()).isNotBlank();
              assertThat(r.stale()).isFalse();
            });

    ResponseEntity<WeatherController.RegionalWeatherView> zealand = controller.forRegion("zealand");
    assertThat(zealand.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(zealand.getBody()).isNotNull();
    assertThat(zealand.getBody().stationId()).isEqualTo("06180");

    ResponseEntity<AltimetryCorrection> corrected =
        controller.correctPressureAltitude(1500.0, "zealand");
    assertThat(corrected.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(corrected.getBody()).isNotNull();
    assertThat(corrected.getBody().corrected()).isTrue();
    assertThat(corrected.getBody().reference()).isEqualTo(AltitudeReference.MEAN_SEA_LEVEL);
    assertThat(corrected.getBody().altitudeFeet()).isCloseTo(859.0, within(5.0));

    ResponseEntity<GeoidUndulation> roskildeGeoid = controller.geoidUndulation(55.5856, 12.1314);
    assertThat(roskildeGeoid.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(roskildeGeoid.getBody()).isNotNull();
    assertThat(roskildeGeoid.getBody().model()).isEqualTo(GeoidModelId.DVR90);
    assertThat(roskildeGeoid.getBody().undulationMetres()).isCloseTo(36.63, within(0.02));

    ResponseEntity<GeoidUndulation> tyraGeoid = controller.geoidUndulation(55.7192, 4.7964);
    assertThat(tyraGeoid.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(tyraGeoid.getBody()).isNotNull();
    assertThat(tyraGeoid.getBody().model()).isEqualTo(GeoidModelId.EGM2008);

    ResponseEntity<HeightAboveGround> roskildeParked =
        controller.heightAboveGround(146.0, 55.5856, 12.1314);
    assertThat(roskildeParked.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(roskildeParked.getBody()).isNotNull();
    assertThat(roskildeParked.getBody().heightAglFeet()).isCloseTo(0.0, within(15.0));

    assertThat(controller.forRegion("unknown-region").getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
  }
}
