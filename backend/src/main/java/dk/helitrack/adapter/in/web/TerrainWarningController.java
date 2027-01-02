package dk.helitrack.adapter.in.web;

import dk.helitrack.adapter.in.security.Clearance;
import dk.helitrack.application.terrain.TerrainWarningService;
import java.util.Objects;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Terrain and obstacle warnings, and which aircraft cannot be watched (Sub-Task 3.4.3). */
@RestController
@RequestMapping("/api/v1/terrain-warnings")
public class TerrainWarningController {

  private final TerrainWarningService service;

  public TerrainWarningController(TerrainWarningService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  @GetMapping
  public TerrainWarningService.Status terrainWarnings(Authentication user) {
    return service.status(Clearance.of(user));
  }
}
