package dk.helitrack.adapter.in.web;

import dk.helitrack.application.airspace.AirspaceCatalogService;
import dk.helitrack.domain.airspace.AirspaceVolume;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoint exposing AIRAC-versioned Danish airspace volumes for current or historical
 * timestamps (Sub-Task 2.5.2; {@code HT-AIR-03}).
 */
@RestController
@RequestMapping("/api/v1/airspace")
public class AirspaceController {

  private final AirspaceCatalogService catalogService;
  private final Clock clock;

  public AirspaceController(AirspaceCatalogService catalogService, Clock clock) {
    this.catalogService = catalogService;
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

  @GetMapping("/cycles")
  public List<String> cycles() {
    return catalogService.loadedCycles();
  }

  public record AirspaceVolumesResponse(
      String queriedAt, int count, List<AirspaceVolume> volumes) {}
}
