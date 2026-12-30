package dk.helitrack.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import dk.helitrack.adapter.out.weather.LocalWeatherStandInAdapter;
import dk.helitrack.adapter.out.weather.WeatherProperties;
import dk.helitrack.application.altimetry.RegionalAltimetryService;
import dk.helitrack.application.live.AirspaceRegion;
import dk.helitrack.application.weather.WeatherCatalogService;
import dk.helitrack.domain.altimetry.AltimetryCorrection;
import dk.helitrack.domain.model.AltitudeReference;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * Verifies {@link WeatherController} exposes current pressure, age, station, DMI attribution, and
 * ISA pressure-to-MSL altimetry correction for every Danish airspace region (Sub-Tasks 2.4.1 and
 * 2.4.2).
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
    WeatherController controller = new WeatherController(catalog, altimetry, clock);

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

    assertThat(controller.forRegion("unknown-region").getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
  }
}
