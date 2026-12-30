package dk.helitrack.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.adapter.out.weather.LocalWeatherStandInAdapter;
import dk.helitrack.adapter.out.weather.WeatherProperties;
import dk.helitrack.application.live.AirspaceRegion;
import dk.helitrack.application.weather.WeatherCatalogService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * Verifies {@link WeatherController} exposes current pressure, age, station, and DMI attribution
 * for every Danish airspace region (Sub-Task 2.4.1).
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
    WeatherController controller = new WeatherController(catalog, clock);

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

    assertThat(controller.forRegion("unknown-region").getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
  }
}
