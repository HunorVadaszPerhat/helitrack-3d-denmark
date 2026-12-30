package dk.helitrack.adapter.in.web;

import dk.helitrack.adapter.out.airspace.AirspaceDatasetLoader;
import dk.helitrack.application.airspace.AirspaceCatalogService;
import dk.helitrack.domain.airspace.AirspaceVolume;
import dk.helitrack.domain.airspace.PolygonRing;
import dk.helitrack.domain.airspace.VerticalLimit;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoint exposing AIRAC-versioned Danish airspace volumes for current or historical
 * timestamps and 3D Cesium extrusion (Sub-Tasks 2.5.2 and 2.5.5; {@code HT-AIR-03}).
 */
@RestController
@RequestMapping("/api/v1/airspace")
public class AirspaceController {

  private final AirspaceCatalogService catalogService;
  private final AirspaceDatasetLoader datasetLoader;
  private final Clock clock;

  public AirspaceController(
      AirspaceCatalogService catalogService, AirspaceDatasetLoader datasetLoader, Clock clock) {
    this.catalogService = catalogService;
    this.datasetLoader = datasetLoader;
    this.clock = clock;
  }

  /**
   * Returns all airspace volumes valid at {@code at} (ISO-8601 UTC instant) or {@code date}
   * (YYYY-MM-DD), defaulting to the current UTC instant ({@code HT-AIR-03}).
   */
  @GetMapping("/volumes")
  public ResponseEntity<AirspaceVolumesResponse> volumes(
      @RequestParam(required = false) String at, @RequestParam(required = false) String date) {
    List<AirspaceVolume> volumes;
    String queriedAt;
    try {
      if (date != null && !date.isBlank()) {
        LocalDate parsed = LocalDate.parse(date.trim());
        volumes = catalogService.volumesValidOn(parsed);
        queriedAt = parsed.toString();
      } else if (at != null && !at.isBlank()) {
        Instant parsed = Instant.parse(at.trim());
        volumes = catalogService.volumesValidAt(parsed);
        queriedAt = parsed.toString();
      } else {
        Instant now = clock.instant();
        volumes = catalogService.volumesValidAt(now);
        queriedAt = now.toString();
      }
    } catch (DateTimeParseException ex) {
      return ResponseEntity.badRequest().build();
    }

    return ResponseEntity.ok(new AirspaceVolumesResponse(queriedAt, volumes.size(), volumes));
  }

  /**
   * Returns 3D-ready airspace volumes with computed {@code active} status and formatted limit
   * labels for CesiumJS extrusion (Sub-Task 2.5.5). Falls back to the built-in synthetic Danish
   * dataset if no AIRAC cycle has been loaded into the database yet.
   */
  @GetMapping("/volumes/3d")
  public ResponseEntity<List<AirspaceVolume3dView>> volumesFor3d(
      @RequestParam(required = false) String at) {
    Instant evaluatedAt;
    try {
      evaluatedAt = (at != null && !at.isBlank()) ? Instant.parse(at.trim()) : clock.instant();
    } catch (DateTimeParseException ex) {
      return ResponseEntity.badRequest().build();
    }

    List<AirspaceVolume> volumes = catalogService.volumesValidAt(evaluatedAt);
    if (volumes.isEmpty()) {
      LocalDate date = evaluatedAt.atZone(ZoneOffset.UTC).toLocalDate();
      volumes =
          datasetLoader.loadDefaultSyntheticDataset().stream()
              .filter(v -> v.validity().isValidOn(date))
              .toList();
    }

    List<AirspaceVolume3dView> views =
        volumes.stream()
            .map(
                v ->
                    new AirspaceVolume3dView(
                        v.designator(),
                        v.name(),
                        v.type().name(),
                        v.airspaceClass().name(),
                        v.boundary().vertices(),
                        v.lowerLimit(),
                        v.upperLimit(),
                        v.lowerLimit().label(),
                        v.upperLimit().label(),
                        v.activity().isActiveAt(evaluatedAt),
                        v.activity().notes(),
                        v.validity().airacCycle(),
                        v.synthetic()))
            .toList();
    return ResponseEntity.ok(views);
  }

  @GetMapping("/cycles")
  public List<String> cycles() {
    return catalogService.loadedCycles();
  }

  public record AirspaceVolumesResponse(
      String queriedAt, int count, List<AirspaceVolume> volumes) {}

  public record AirspaceVolume3dView(
      String designator,
      String name,
      String type,
      String airspaceClass,
      List<PolygonRing.Vertex> vertices,
      VerticalLimit lowerLimit,
      VerticalLimit upperLimit,
      String lowerLimitLabel,
      String upperLimitLabel,
      boolean active,
      String activityNotes,
      String airacCycle,
      boolean synthetic) {}
}
