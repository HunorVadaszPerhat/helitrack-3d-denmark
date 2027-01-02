package dk.helitrack.adapter.in.web;

import dk.helitrack.adapter.in.security.Clearance;
import dk.helitrack.adapter.out.airspace.AirspaceDatasetLoader;
import dk.helitrack.application.airspace.AirspaceCatalogService;
import dk.helitrack.application.airspace.TemporaryActivationRegistry;
import dk.helitrack.domain.airspace.AirspaceVolume;
import dk.helitrack.domain.airspace.PolygonRing;
import dk.helitrack.domain.airspace.TemporaryActivation;
import dk.helitrack.domain.airspace.VerticalLimit;
import dk.helitrack.domain.release.ReleaseLabel;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Optional;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoint exposing AIRAC-versioned Danish airspace volumes, 3D Cesium extrusion, and
 * manual/NOTAM temporary activation windows (Sub-Tasks 2.5.2, 2.5.5, and 2.5.6; {@code HT-AIR-03}).
 */
@RestController
@RequestMapping("/api/v1/airspace")
public class AirspaceController {

  private final AirspaceCatalogService catalogService;
  private final AirspaceDatasetLoader datasetLoader;
  private final TemporaryActivationRegistry activationRegistry;
  private final Clock clock;

  public AirspaceController(
      AirspaceCatalogService catalogService,
      AirspaceDatasetLoader datasetLoader,
      TemporaryActivationRegistry activationRegistry,
      Clock clock) {
    this.catalogService = catalogService;
    this.datasetLoader = datasetLoader;
    this.activationRegistry = activationRegistry;
    this.clock = clock;
  }

  /**
   * Returns all airspace volumes valid at {@code at} (ISO-8601 UTC instant) or {@code date}
   * (YYYY-MM-DD), defaulting to the current UTC instant ({@code HT-AIR-03}).
   */
  @GetMapping("/volumes")
  public ResponseEntity<AirspaceVolumesResponse> volumes(
      @RequestParam(required = false) String at,
      @RequestParam(required = false) String date,
      Authentication user) {
    ReleaseLabel clearance = Clearance.of(user);
    List<AirspaceVolume> volumes;
    String queriedAt;
    try {
      if (date != null && !date.isBlank()) {
        LocalDate parsed = LocalDate.parse(date.trim());
        volumes = catalogService.volumesValidOn(parsed, clearance);
        queriedAt = parsed.toString();
      } else if (at != null && !at.isBlank()) {
        Instant parsed = Instant.parse(at.trim());
        volumes = catalogService.volumesValidAt(parsed, clearance);
        queriedAt = parsed.toString();
      } else {
        Instant now = clock.instant();
        volumes = catalogService.volumesValidAt(now, clearance);
        queriedAt = now.toString();
      }
    } catch (DateTimeParseException ex) {
      return ResponseEntity.badRequest().build();
    }

    return ResponseEntity.ok(new AirspaceVolumesResponse(queriedAt, volumes.size(), volumes));
  }

  /**
   * Returns 3D-ready airspace volumes with computed {@code active} status (standing schedule OR
   * temporary manual/NOTAM activation) and formatted limit labels for CesiumJS extrusion (Sub-Tasks
   * 2.5.5 & 2.5.6).
   */
  @GetMapping("/volumes/3d")
  public ResponseEntity<List<AirspaceVolume3dView>> volumesFor3d(
      @RequestParam(required = false) String at, Authentication user) {
    ReleaseLabel clearance = Clearance.of(user);
    Instant evaluatedAt;
    try {
      evaluatedAt = (at != null && !at.isBlank()) ? Instant.parse(at.trim()) : clock.instant();
    } catch (DateTimeParseException ex) {
      return ResponseEntity.badRequest().build();
    }

    List<AirspaceVolume> volumes = catalogService.volumesValidAt(evaluatedAt, clearance);
    if (volumes.isEmpty()) {
      LocalDate date = evaluatedAt.atZone(ZoneOffset.UTC).toLocalDate();
      volumes =
          datasetLoader.loadDefaultSyntheticDataset().stream()
              .filter(v -> v.validity().isValidOn(date) && v.label().isReleasedTo(clearance))
              .toList();
    }

    List<AirspaceVolume3dView> views =
        volumes.stream()
            .map(
                v -> {
                  Optional<TemporaryActivation> temp =
                      activationRegistry.findActiveWindow(v.designator(), evaluatedAt);
                  boolean active = v.activity().isActiveAt(evaluatedAt) || temp.isPresent();
                  String notes =
                      temp.map(t -> v.activity().notes() + " | " + t.source() + ": " + t.reason())
                          .orElse(v.activity().notes());
                  return new AirspaceVolume3dView(
                      v.designator(),
                      v.name(),
                      v.type().name(),
                      v.airspaceClass().name(),
                      v.boundary().vertices(),
                      v.lowerLimit(),
                      v.upperLimit(),
                      v.lowerLimit().label(),
                      v.upperLimit().label(),
                      active,
                      notes,
                      v.validity().airacCycle(),
                      v.synthetic(),
                      v.label());
                })
            .toList();
    return ResponseEntity.ok(views);
  }

  /** Lists registered temporary activations, optionally filtered to those active at {@code at}. */
  @GetMapping("/activations")
  public ResponseEntity<List<TemporaryActivation>> listActivations(
      @RequestParam(required = false) String at) {
    if (at == null || at.isBlank()) {
      return ResponseEntity.ok(activationRegistry.listAll());
    }
    try {
      return ResponseEntity.ok(activationRegistry.listActiveAt(Instant.parse(at.trim())));
    } catch (DateTimeParseException ex) {
      return ResponseEntity.badRequest().build();
    }
  }

  /** Activates an airspace area manually for a UTC time window (Sub-Task 2.5.6). */
  @PostMapping("/activations/manual")
  public ResponseEntity<TemporaryActivation> activateManual(
      @RequestBody ManualActivationRequest request) {
    if (request == null
        || request.designator() == null
        || request.activeFrom() == null
        || request.activeUntil() == null) {
      return ResponseEntity.badRequest().build();
    }
    try {
      Instant from = Instant.parse(request.activeFrom().trim());
      Instant until = Instant.parse(request.activeUntil().trim());
      TemporaryActivation created =
          activationRegistry.activateManual(request.designator(), from, until, request.reason());
      return ResponseEntity.ok(created);
    } catch (DateTimeParseException | IllegalArgumentException ex) {
      return ResponseEntity.badRequest().build();
    }
  }

  /** Parses an ICAO NOTAM (Q-line + B)/C) times) and registers a temporary activation (2.5.6). */
  @PostMapping("/activations/notam")
  public ResponseEntity<TemporaryActivation> activateFromNotam(
      @RequestBody NotamActivationRequest request) {
    if (request == null || request.notamText() == null || request.notamText().isBlank()) {
      return ResponseEntity.badRequest().build();
    }
    try {
      TemporaryActivation created =
          activationRegistry.activateFromNotam(request.notamText(), request.designator());
      return ResponseEntity.ok(created);
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest().build();
    }
  }

  /** Revokes a temporary activation by ID (Sub-Task 2.5.6). */
  @DeleteMapping("/activations/{id}")
  public ResponseEntity<Void> revokeActivation(@PathVariable String id) {
    return activationRegistry.revoke(id)
        ? ResponseEntity.noContent().build()
        : ResponseEntity.notFound().build();
  }

  @GetMapping("/cycles")
  public List<String> cycles(Authentication user) {
    return catalogService.loadedCycles(Clearance.of(user));
  }

  public record ManualActivationRequest(
      String designator, String activeFrom, String activeUntil, String reason) {}

  public record NotamActivationRequest(String notamText, String designator) {}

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
      boolean synthetic,
      ReleaseLabel label) {}
}
