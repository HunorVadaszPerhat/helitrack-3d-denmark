package dk.helitrack.adapter.out.weather;

import dk.helitrack.application.weather.WeatherCatalogService;
import dk.helitrack.application.weather.WeatherObservationPort;
import dk.helitrack.domain.weather.WeatherObservation;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Outbound adapter for the Danish Meteorological Institute (DMI) Open Data MetObs v2 API (Sub-Task
 * 2.4.1).
 *
 * <p>Since 2 December 2025, DMI Open Data requires no API key or registration. Licence is CC BY
 * 4.0 and DMI is credited on screen. Sea-level pressure ({@code pressure_at_sea}) is used as a
 * close stand-in for aerodrome QNH at Danish elevations.
 */
public class DmiOpenDataWeatherAdapter implements WeatherObservationPort {

  private static final Logger log = LoggerFactory.getLogger(DmiOpenDataWeatherAdapter.class);
  private static final double METRES_PER_SECOND_TO_KNOTS = 1.9438444924406;
  private static final String SOURCE_NAME = "DMI Open Data (CC BY 4.0)";

  private static final Map<String, StationMetadata> STATIONS =
      Map.of(
          WeatherCatalogService.STATION_KASTRUP,
          new StationMetadata("Københavns Lufthavn (EKCH)", 55.6159, 12.6454),
          WeatherCatalogService.STATION_ROSKILDE,
          new StationMetadata("Roskilde Lufthavn (EKRK)", 55.5856, 12.1314),
          WeatherCatalogService.STATION_ESBJERG,
          new StationMetadata("Esbjerg Lufthavn (EKEB)", 55.5259, 8.5534),
          WeatherCatalogService.STATION_THYBORON,
          new StationMetadata("Thyborøn (North Sea Coast)", 56.7069, 8.2188));

  private final RestClient restClient;
  private final WeatherProperties properties;
  private final Clock clock;

  public DmiOpenDataWeatherAdapter(
      RestClient restClient, WeatherProperties properties, Clock clock) {
    this.restClient = Objects.requireNonNull(restClient, "restClient must not be null");
    this.properties = Objects.requireNonNull(properties, "properties must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  @Override
  public Map<String, WeatherObservation> fetchLatestObservations() {
    Instant ingestedAt = clock.instant();
    Map<String, WeatherObservation> results = new LinkedHashMap<>();

    for (Map.Entry<String, StationMetadata> entry : STATIONS.entrySet()) {
      String stationId = entry.getKey();
      StationMetadata meta = entry.getValue();
      try {
        String uri =
            UriComponentsBuilder.fromUriString(properties.getDmiBaseUrl())
                .queryParam("stationId", stationId)
                .queryParam("period", "latest-hour")
                .queryParam("limit", 100)
                .toUriString();

        DmiFeatureCollection collection =
            restClient.get().uri(uri).retrieve().body(DmiFeatureCollection.class);
        WeatherObservation observation = parseStation(stationId, meta, collection, ingestedAt);
        if (observation != null) {
          results.put(stationId, observation);
        }
      } catch (RestClientException ex) {
        log.warn("Failed to fetch DMI Open Data for station {}: {}", stationId, ex.getMessage());
      }
    }
    return results;
  }

  private WeatherObservation parseStation(
      String stationId,
      StationMetadata meta,
      DmiFeatureCollection collection,
      Instant ingestedAt) {
    if (collection == null || collection.features() == null || collection.features().isEmpty()) {
      return null;
    }

    Double pressureHpa = null;
    Instant pressureObservedAt = null;
    Double windSpeedKt = null;
    Double windDirDeg = null;
    Double visibilityM = null;
    Double cloudCoverPct = null;
    Double tempDryC = null;
    double lat = meta.latitude();
    double lon = meta.longitude();

    for (DmiFeature feature : collection.features()) {
      if (feature == null || feature.properties() == null) {
        continue;
      }
      DmiProperties props = feature.properties();
      if (props.parameterId() == null || props.value() == null || props.observed() == null) {
        continue;
      }
      Instant observed = Instant.parse(props.observed());
      if (feature.geometry() != null
          && feature.geometry().coordinates() != null
          && feature.geometry().coordinates().size() >= 2) {
        lon = feature.geometry().coordinates().get(0);
        lat = feature.geometry().coordinates().get(1);
      }

      switch (props.parameterId()) {
        case "pressure_at_sea" -> {
          if (pressureObservedAt == null || observed.isAfter(pressureObservedAt)) {
            pressureHpa = props.value();
            pressureObservedAt = observed;
          }
        }
        case "wind_speed" -> windSpeedKt = props.value() * METRES_PER_SECOND_TO_KNOTS;
        case "wind_dir" -> windDirDeg = props.value();
        case "visibility" -> visibilityM = props.value();
        case "cloud_cover" -> cloudCoverPct = props.value();
        case "temp_dry" -> tempDryC = props.value();
        default -> {
          // Ignore non-aviation parameters returned in the latest-hour window.
        }
      }
    }

    if (pressureHpa == null || pressureObservedAt == null) {
      return null;
    }

    return new WeatherObservation(
        stationId,
        meta.name(),
        lat,
        lon,
        pressureHpa,
        windSpeedKt,
        windDirDeg,
        visibilityM,
        cloudCoverPct,
        tempDryC,
        pressureObservedAt,
        ingestedAt,
        SOURCE_NAME,
        false);
  }

  private record StationMetadata(String name, double latitude, double longitude) {}

  /** Minimal GeoJSON FeatureCollection DTO matching DMI Open Data MetObs v2. */
  public record DmiFeatureCollection(String type, List<DmiFeature> features) {}

  public record DmiFeature(String type, DmiGeometry geometry, DmiProperties properties) {}

  public record DmiGeometry(String type, List<Double> coordinates) {}

  public record DmiProperties(
      String stationId, String parameterId, Double value, String observed) {}
}
