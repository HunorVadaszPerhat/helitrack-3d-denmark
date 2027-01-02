package dk.helitrack.adapter.in.web;

import dk.helitrack.adapter.in.security.Clearance;
import dk.helitrack.application.trail.TrailQueryService;
import dk.helitrack.application.trail.TrailQueryService.TrailQueryResult;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.trail.TrailSegment;
import dk.helitrack.domain.trail.TrailSimplifier;
import dk.helitrack.domain.trail.TrailVertex;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoint serving 3D simplified flight trails with time-window, tolerance, and format
 * parameters ({@code geojson} or compact {@code json}) and Tomcat HTTP gzip compression (Sub-Task
 * 2.2.4, {@code HT-TRL-02}, {@code HT-TRL-03}).
 */
@RestController
@RequestMapping("/api/v1/tracks/{icao24}/trail")
public class TrailController {

  public static final MediaType APPLICATION_GEO_JSON =
      MediaType.parseMediaType("application/geo+json");

  private static final Duration DEFAULT_WINDOW = Duration.ofHours(6);

  private final TrailQueryService trailQueryService;

  public TrailController(TrailQueryService trailQueryService) {
    this.trailQueryService =
        Objects.requireNonNull(trailQueryService, "trailQueryService must not be null");
  }

  @GetMapping
  public ResponseEntity<Object> getTrail(
      @PathVariable("icao24") String rawIcao24,
      @RequestParam(name = "from", required = false) Instant from,
      @RequestParam(name = "to", required = false) Instant to,
      @RequestParam(name = "horizontalToleranceMetres", defaultValue = "50.0")
          double horizontalToleranceMetres,
      @RequestParam(name = "verticalToleranceFeet", defaultValue = "50.0")
          double verticalToleranceFeet,
      @RequestParam(name = "format", defaultValue = "geojson") String format,
      Authentication user) {

    Icao24 icao24 = Icao24.of(rawIcao24);
    Instant effectiveTo = to != null ? to : Instant.now();
    Instant effectiveFrom = from != null ? from : effectiveTo.minus(DEFAULT_WINDOW);
    String normalizedFormat = format.trim().toLowerCase(Locale.ROOT);

    if (!normalizedFormat.equals("geojson") && !normalizedFormat.equals("json")) {
      throw new IllegalArgumentException(
          "Unsupported trail format '" + format + "'; expected 'geojson' or 'json'");
    }

    TrailQueryResult result =
        trailQueryService.queryTrail(
            Clearance.of(user),
            icao24,
            effectiveFrom,
            effectiveTo,
            horizontalToleranceMetres,
            verticalToleranceFeet);

    if (normalizedFormat.equals("geojson")) {
      return ResponseEntity.ok()
          .contentType(APPLICATION_GEO_JSON)
          .body(toGeoJson(result));
    }

    return ResponseEntity.ok()
        .contentType(MediaType.APPLICATION_JSON)
        .body(toCompactJson(result));
  }

  private static Map<String, Object> toGeoJson(TrailQueryResult result) {
    List<Map<String, Object>> features =
        result.segments().stream().map(TrailController::toGeoJsonFeature).toList();

    Map<String, Object> properties = new LinkedHashMap<>();
    properties.put("icao24", result.icao24().hex());
    properties.put("from", result.from().toString());
    properties.put("to", result.to().toString());
    properties.put("horizontalToleranceMetres", result.horizontalToleranceMetres());
    properties.put("verticalToleranceFeet", result.verticalToleranceFeet());
    properties.put("rawPointCount", result.rawPointCount());
    properties.put("simplifiedPointCount", result.simplifiedPointCount());
    properties.put("segmentCount", result.segments().size());

    Map<String, Object> fc = new LinkedHashMap<>();
    fc.put("type", "FeatureCollection");
    fc.put("properties", properties);
    fc.put("features", features);
    return fc;
  }

  private static Map<String, Object> toGeoJsonFeature(TrailSegment segment) {
    List<double[]> coords =
        segment.vertices().stream()
            .map(
                v ->
                    new double[] {
                      round5(v.longitudeDeg()),
                      round5(v.latitudeDeg()),
                      round1(v.altitudeMetres())
                    })
            .toList();

    Map<String, Object> geometry = new LinkedHashMap<>();
    geometry.put("type", "LineString");
    geometry.put("coordinates", coords);

    Map<String, Object> props = new LinkedHashMap<>();
    props.put("icao24", segment.icao24().hex());
    props.put("sourceId", segment.sourceId());
    props.put("verticalReference", segment.verticalReference().name());
    props.put("startedAt", segment.startedAt().toString());
    props.put("endedAt", segment.endedAt().toString());
    props.put("pointCount", segment.pointCount());

    Map<String, Object> feature = new LinkedHashMap<>();
    feature.put("type", "Feature");
    feature.put("geometry", geometry);
    feature.put("properties", props);
    return feature;
  }

  private static CompactTrailResponse toCompactJson(TrailQueryResult result) {
    List<CompactTrailSegment> segments =
        result.segments().stream()
            .map(
                seg ->
                    new CompactTrailSegment(
                        seg.sourceId(),
                        seg.verticalReference().name(),
                        seg.startedAt(),
                        seg.endedAt(),
                        seg.pointCount(),
                        seg.vertices().stream()
                            .map(TrailController::toCompactPoint)
                            .toList()))
            .toList();

    return new CompactTrailResponse(
        result.icao24().hex(),
        result.from(),
        result.to(),
        result.horizontalToleranceMetres(),
        result.verticalToleranceFeet(),
        result.rawPointCount(),
        result.simplifiedPointCount(),
        segments);
  }

  private static Object[] toCompactPoint(TrailVertex v) {
    return new Object[] {
      round5(v.longitudeDeg()),
      round5(v.latitudeDeg()),
      round1(v.altitudeMetres()),
      v.timestamp().toEpochMilli()
    };
  }

  private static double round5(double val) {
    return Math.round(val * 100_000.0) / 100_000.0;
  }

  private static double round1(double val) {
    return Math.round(val * 10.0) / 10.0;
  }

  public record CompactTrailSegment(
      String sourceId,
      String verticalReference,
      Instant startedAt,
      Instant endedAt,
      int pointCount,
      List<Object[]> points) {}

  public record CompactTrailResponse(
      String icao24,
      Instant from,
      Instant to,
      double horizontalToleranceMetres,
      double verticalToleranceFeet,
      int rawPointCount,
      int simplifiedPointCount,
      List<CompactTrailSegment> segments) {}
}
