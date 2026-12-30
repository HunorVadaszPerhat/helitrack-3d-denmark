package dk.helitrack.adapter.in.web;

import dk.helitrack.application.altimetry.RegionalAltimetryService;
import dk.helitrack.application.live.AirspaceRegion;
import dk.helitrack.application.weather.WeatherCatalogService;
import dk.helitrack.domain.altimetry.AltimetryCorrection;
import dk.helitrack.domain.altimetry.CoarseDanishTerrainService;
import dk.helitrack.domain.altimetry.DanishGeoidService;
import dk.helitrack.domain.altimetry.GeoidUndulation;
import dk.helitrack.domain.altimetry.HeightAboveGround;
import dk.helitrack.domain.model.AltitudeUnit;
import dk.helitrack.domain.model.PressureAltitude;
import dk.helitrack.domain.weather.RegionalWeatherSnapshot;
import dk.helitrack.domain.weather.WeatherObservation;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoint exposing regional Danish sea-level pressure (QNH stand-in), wind, visibility,
 * cloud cover, temperature, observation age, station identity, DMI CC BY 4.0 attribution, ISA
 * pressure-to-MSL altimetry correction, DVR90/EGM2008 geoid undulation, and coarse-terrain height
 * above ground (Sub-Tasks 2.4.1–2.4.4).
 */
@RestController
@RequestMapping("/api/v1/weather")
public class WeatherController {

  private final WeatherCatalogService weatherCatalogService;
  private final RegionalAltimetryService altimetryService;
  private final DanishGeoidService geoidService;
  private final CoarseDanishTerrainService terrainService;
  private final Clock clock;

  public WeatherController(
      WeatherCatalogService weatherCatalogService,
      RegionalAltimetryService altimetryService,
      DanishGeoidService geoidService,
      CoarseDanishTerrainService terrainService,
      Clock clock) {
    this.weatherCatalogService = weatherCatalogService;
    this.altimetryService = altimetryService;
    this.geoidService = geoidService;
    this.terrainService = terrainService;
    this.clock = clock;
  }

  @GetMapping("/regions")
  public RegionalWeatherResponse allRegions() {
    List<RegionalWeatherView> regions =
        weatherCatalogService.allRegions().stream().map(WeatherController::toView).toList();
    return new RegionalWeatherResponse(
        RegionalWeatherSnapshot.DMI_ATTRIBUTION, clock.instant(), regions);
  }

  @GetMapping("/regions/{regionId}")
  public ResponseEntity<RegionalWeatherView> forRegion(@PathVariable String regionId) {
    AirspaceRegion region;
    try {
      region = AirspaceRegion.fromId(regionId);
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest().build();
    }
    return weatherCatalogService
        .forRegion(region)
        .map(WeatherController::toView)
        .map(ResponseEntity::ok)
        .orElseGet(() -> ResponseEntity.notFound().build());
  }

  @GetMapping("/altimetry/correct")
  public ResponseEntity<AltimetryCorrection> correctPressureAltitude(
      @RequestParam double pressureAltitudeFt,
      @RequestParam(defaultValue = "denmark") String regionId) {
    AirspaceRegion region;
    try {
      region = AirspaceRegion.fromId(regionId);
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest().build();
    }
    AltimetryCorrection result =
        altimetryService.correctForRegion(
            PressureAltitude.of(pressureAltitudeFt, AltitudeUnit.FEET), region);
    return ResponseEntity.ok(result);
  }

  @GetMapping("/geoid")
  public ResponseEntity<GeoidUndulation> geoidUndulation(
      @RequestParam double lat, @RequestParam double lon) {
    try {
      return ResponseEntity.ok(geoidService.undulationAt(lat, lon));
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest().build();
    }
  }

  @GetMapping("/agl")
  public ResponseEntity<HeightAboveGround> heightAboveGround(
      @RequestParam double altitudeMslFt, @RequestParam double lat, @RequestParam double lon) {
    try {
      return ResponseEntity.ok(terrainService.heightAboveGround(altitudeMslFt, lat, lon));
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest().build();
    }
  }

  private static RegionalWeatherView toView(RegionalWeatherSnapshot snapshot) {
    WeatherObservation obs = snapshot.observation();
    return new RegionalWeatherView(
        snapshot.regionId(),
        snapshot.regionName(),
        obs.stationId(),
        obs.stationName(),
        obs.latitude(),
        obs.longitude(),
        obs.pressureHpa(),
        obs.windSpeedKnots(),
        obs.windDirectionDeg(),
        obs.visibilityMetres(),
        obs.cloudCoverPercent(),
        obs.temperatureCelsius(),
        obs.observedAt(),
        snapshot.ageSeconds(),
        snapshot.stale(),
        obs.simulated(),
        obs.source(),
        snapshot.attribution());
  }

  public record RegionalWeatherResponse(
      String attribution, Instant evaluatedAt, List<RegionalWeatherView> regions) {}

  public record RegionalWeatherView(
      String regionId,
      String regionName,
      String stationId,
      String stationName,
      double latitude,
      double longitude,
      double pressureHpa,
      Double windSpeedKnots,
      Double windDirectionDeg,
      Double visibilityMetres,
      Double cloudCoverPercent,
      Double temperatureCelsius,
      Instant observedAt,
      long ageSeconds,
      boolean stale,
      boolean simulated,
      String source,
      String attribution) {}
}
