package dk.helitrack.adapter.out.weather;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import dk.helitrack.application.live.AirspaceRegion;
import dk.helitrack.application.weather.WeatherCatalogService;
import dk.helitrack.domain.weather.RegionalWeatherSnapshot;
import dk.helitrack.domain.weather.WeatherObservation;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * Verifies Sub-Task 2.4.1 ("DMI open data for sea-level pressure, wind, visibility, cloud and
 * temperature; each region has a current pressure value with its age and station, and DMI is
 * credited on screen").
 */
class DmiOpenDataWeatherAdapterTest {

  private static final Instant NOW = Instant.parse("2026-12-30T16:00:00Z");

  @Test
  void parsesDmiOpenDataGeoJsonWithoutApiKeyAndPopulatesAllRegions() {
    RestClient.Builder builder = RestClient.builder();
    MockRestServiceServer server = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(true).build();

    WeatherProperties props = new WeatherProperties();
    props.setSource("dmi");
    props.setDmiBaseUrl("https://opendataapi.dmi.dk/v2/metObs/collections/observation/items");

    stubStation(server, "06180", 990.0, 7.2, 270.0, 10000.0, 45.0, 6.5, "2026-12-30T15:50:00Z");
    stubStation(server, "06170", 990.2, 6.0, 265.0, 9500.0, 50.0, 6.0, "2026-12-30T15:52:00Z");
    stubStation(server, "06080", 988.5, 9.5, 275.0, 8000.0, 65.0, 7.2, "2026-12-30T15:55:00Z");
    stubStation(server, "06052", 987.8, 11.0, 280.0, 7500.0, 75.0, 7.8, "2026-12-30T15:54:00Z");

    Clock fixedClock = Clock.fixed(NOW, ZoneOffset.UTC);
    DmiOpenDataWeatherAdapter adapter =
        new DmiOpenDataWeatherAdapter(builder.build(), props, fixedClock);

    Map<String, WeatherObservation> obs = adapter.fetchLatestObservations();
    server.verify();

    assertThat(obs).hasSize(4);
    WeatherObservation kastrup = obs.get("06180");
    assertThat(kastrup.pressureHpa()).isCloseTo(990.0, within(0.01));
    assertThat(kastrup.windSpeedKnots()).isCloseTo(7.2 * 1.9438444924406, within(0.05));
    assertThat(kastrup.windDirectionDeg()).isCloseTo(270.0, within(0.01));
    assertThat(kastrup.visibilityMetres()).isCloseTo(10000.0, within(0.01));
    assertThat(kastrup.cloudCoverPercent()).isCloseTo(45.0, within(0.01));
    assertThat(kastrup.temperatureCelsius()).isCloseTo(6.5, within(0.01));
    assertThat(kastrup.simulated()).isFalse();
    assertThat(kastrup.ageSeconds(NOW)).isEqualTo(600L);
    assertThat(kastrup.isPressureStale(NOW)).isFalse();

    // Verify all 4 operational regions resolve a current pressure, age, station, and DMI credit.
    WeatherCatalogService catalog = new WeatherCatalogService(() -> obs, fixedClock);
    List<RegionalWeatherSnapshot> regions = catalog.allRegions();
    assertThat(regions).hasSize(AirspaceRegion.values().length);
    for (RegionalWeatherSnapshot snapshot : regions) {
      assertThat(snapshot.observation().pressureHpa()).isBetween(850.0, 1085.0);
      assertThat(snapshot.ageSeconds()).isBetween(300L, 600L);
      assertThat(snapshot.observation().stationId()).isNotBlank();
      assertThat(snapshot.attribution()).contains("Danish Meteorological Institute (DMI)");
      assertThat(snapshot.attribution()).contains("CC BY 4.0");
    }
  }

  private static void stubStation(
      MockRestServiceServer server,
      String stationId,
      double pressureHpa,
      double windMs,
      double windDirDeg,
      double visibilityM,
      double cloudPct,
      double tempC,
      String observedIso) {
    String url =
        "https://opendataapi.dmi.dk/v2/metObs/collections/observation/items?stationId="
            + stationId
            + "&period=latest-hour&limit=100";
    String geoJson =
        """
        {
          "type": "FeatureCollection",
          "features": [
            {"type":"Feature","geometry":{"type":"Point","coordinates":[12.6454,55.6159]},"properties":{"stationId":"%s","parameterId":"pressure_at_sea","value":%s,"observed":"%s"}},
            {"type":"Feature","geometry":{"type":"Point","coordinates":[12.6454,55.6159]},"properties":{"stationId":"%s","parameterId":"wind_speed","value":%s,"observed":"%s"}},
            {"type":"Feature","geometry":{"type":"Point","coordinates":[12.6454,55.6159]},"properties":{"stationId":"%s","parameterId":"wind_dir","value":%s,"observed":"%s"}},
            {"type":"Feature","geometry":{"type":"Point","coordinates":[12.6454,55.6159]},"properties":{"stationId":"%s","parameterId":"visibility","value":%s,"observed":"%s"}},
            {"type":"Feature","geometry":{"type":"Point","coordinates":[12.6454,55.6159]},"properties":{"stationId":"%s","parameterId":"cloud_cover","value":%s,"observed":"%s"}},
            {"type":"Feature","geometry":{"type":"Point","coordinates":[12.6454,55.6159]},"properties":{"stationId":"%s","parameterId":"temp_dry","value":%s,"observed":"%s"}}
          ]
        }
        """
            .formatted(
                stationId, pressureHpa, observedIso,
                stationId, windMs, observedIso,
                stationId, windDirDeg, observedIso,
                stationId, visibilityM, observedIso,
                stationId, cloudPct, observedIso,
                stationId, tempC, observedIso);

    server
        .expect(requestTo(url))
        .andExpect(headerDoesNotExist("X-Gravitee-Api-Key"))
        .andRespond(withSuccess(geoJson, MediaType.APPLICATION_JSON));
  }
}
