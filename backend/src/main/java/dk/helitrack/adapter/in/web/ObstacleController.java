package dk.helitrack.adapter.in.web;

import dk.helitrack.adapter.in.security.Clearance;
import dk.helitrack.application.obstacle.HoistExceptionRegistry;
import dk.helitrack.application.obstacle.ObstacleCatalogService;
import dk.helitrack.application.obstacle.ObstacleClearanceService;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.obstacle.AircraftObstacleClearance;
import dk.helitrack.domain.obstacle.ClearanceMargins;
import dk.helitrack.domain.obstacle.HoistException;
import dk.helitrack.domain.obstacle.ObstacleClearanceResult;
import dk.helitrack.domain.obstacle.RejectedTurbineRow;
import dk.helitrack.domain.obstacle.TurbineImportReport;
import dk.helitrack.domain.obstacle.TurbineObstacleGeometry;
import dk.helitrack.domain.obstacle.WindTurbine;
import dk.helitrack.domain.release.AircraftLabels;
import java.security.Principal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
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
 * REST endpoint exposing offshore wind turbine obstacle data, computed 3D tip-height geometry,
 * 3D clearance evaluation, hoist exceptions, source attribution, register date, and DEA CSV import
 * accounting (Sub-Tasks 2.6.1–2.6.4; {@code HT-OBS-01}, {@code HT-OBS-02}, {@code HT-OBS-03}).
 */
@RestController
@RequestMapping("/api/v1/obstacles/turbines")
public class ObstacleController {

  private final ObstacleCatalogService catalogService;
  private final ObstacleClearanceService clearanceService;
  private final HoistExceptionRegistry hoistExceptionRegistry;
  private final AircraftLabels labels;
  private final Clock clock;

  public ObstacleController(
      ObstacleCatalogService catalogService,
      ObstacleClearanceService clearanceService,
      HoistExceptionRegistry hoistExceptionRegistry,
      AircraftLabels labels,
      Clock clock) {
    this.catalogService = catalogService;
    this.clearanceService = clearanceService;
    this.hoistExceptionRegistry = hoistExceptionRegistry;
    this.labels = labels;
    this.clock = clock;
  }

  /** Returns all offshore wind turbines along with data source and register date ({@code HT-OBS-02}). */
  @GetMapping
  public ResponseEntity<TurbineCatalogResponse> listOffshoreTurbines() {
    List<WindTurbine> turbines = catalogService.listOffshoreTurbines();
    String source =
        turbines.isEmpty() ? ObstacleCatalogService.DEFAULT_SOURCE : turbines.getFirst().source();
    String registerDate =
        turbines.isEmpty()
            ? ObstacleCatalogService.DEFAULT_SAMPLE_DATE.toString()
            : turbines.getFirst().registerDate().toString();
    return ResponseEntity.ok(
        new TurbineCatalogResponse(source, registerDate, turbines.size(), turbines));
  }

  /**
   * Returns computed 3D obstacle geometry (tip height MSL, rotor radius, and missing-foundation
   * flags) for all offshore wind turbines (Sub-Task 2.6.2; {@code HT-OBS-02}).
   */
  @GetMapping("/geometry")
  public ResponseEntity<TurbineGeometryResponse> listOffshoreGeometry() {
    List<WindTurbine> turbines = catalogService.listOffshoreTurbines();
    if (turbines.isEmpty()) {
      turbines = catalogService.readSampleTurbines();
    }
    String source =
        turbines.isEmpty() ? ObstacleCatalogService.DEFAULT_SOURCE : turbines.getFirst().source();
    String registerDate =
        turbines.isEmpty()
            ? ObstacleCatalogService.DEFAULT_SAMPLE_DATE.toString()
            : turbines.getFirst().registerDate().toString();
    List<TurbineObstacleGeometry> geometries =
        turbines.stream().map(TurbineObstacleGeometry::from).toList();
    long missingFoundationCount =
        geometries.stream().filter(TurbineObstacleGeometry::foundationHeightMissing).count();
    return ResponseEntity.ok(
        new TurbineGeometryResponse(
            source, registerDate, geometries.size(), (int) missingFoundationCount, geometries));
  }

  /**
   * Evaluates 3D clearance from an aircraft position (WGS-84 lat/lon + MSL altitude in metres) to
   * all nearby offshore turbines using separate horizontal and vertical margins (Sub-Task 2.6.3;
   * {@code HT-OBS-01}).
   */
  @GetMapping("/clearance")
  public ResponseEntity<List<ObstacleClearanceResult>> evaluateClearance(
      @RequestParam double lat,
      @RequestParam double lon,
      @RequestParam double altMslM,
      @RequestParam(required = false) Double horizMarginM,
      @RequestParam(required = false) Double vertMarginM) {
    try {
      return ResponseEntity.ok(
          clearanceService.evaluateTrack(lat, lon, altMslM, buildMargins(horizMarginM, vertMarginM)));
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest().build();
    }
  }

  /**
   * Evaluates 3D clearance for a specific aircraft at {@code at} (defaulting to current UTC),
   * applying any active hoist exception for that exact aircraft and turbine (Sub-Task 2.6.4; {@code
   * HT-OBS-03}).
   */
  @GetMapping("/clearance/aircraft")
  public ResponseEntity<List<AircraftObstacleClearance>> evaluateClearanceForAircraft(
      @RequestParam String icao24,
      @RequestParam double lat,
      @RequestParam double lon,
      @RequestParam double altMslM,
      @RequestParam(required = false) String at,
      @RequestParam(required = false) Double horizMarginM,
      @RequestParam(required = false) Double vertMarginM,
      Authentication user) {
    try {
      Instant evaluatedAt =
          (at != null && !at.isBlank()) ? Instant.parse(at.trim()) : clock.instant();
      // An exception says what somebody plans with this aircraft (Sub-Task 3.6.3).
      boolean mayKnow = labels.of(Icao24.of(icao24.strip())).isReleasedTo(Clearance.of(user));
      return ResponseEntity.ok(
          clearanceService
              .evaluateTrackForAircraft(
                  icao24, lat, lon, altMslM, evaluatedAt, buildMargins(horizMarginM, vertMarginM))
              .stream()
              .map(each -> mayKnow ? each : each.withoutException())
              .toList());
    } catch (DateTimeParseException | IllegalArgumentException ex) {
      return ResponseEntity.badRequest().build();
    }
  }

  /** Lists hoist exceptions, optionally filtered to those active at {@code at} (Sub-Task 2.6.4). */
  @GetMapping("/hoist-exceptions")
  public ResponseEntity<List<HoistException>> listHoistExceptions(
      @RequestParam(required = false) String at) {
    if (at == null || at.isBlank()) {
      return ResponseEntity.ok(hoistExceptionRegistry.listAll());
    }
    try {
      return ResponseEntity.ok(hoistExceptionRegistry.listActiveAt(Instant.parse(at.trim())));
    } catch (DateTimeParseException ex) {
      return ResponseEntity.badRequest().build();
    }
  }

  /**
   * Approves a time-limited hoist exception for ONE aircraft at ONE turbine ({@code HT-OBS-03}). Who
   * approves it is taken from the token (Sub-Task 3.6.2).
   */
  @PostMapping("/hoist-exceptions")
  public ResponseEntity<HoistException> approveHoistException(
      @RequestBody HoistExceptionRequest request, Principal supervisor) {
    if (request == null
        || request.icao24() == null
        || request.turbineGsrnId() == null
        || request.validFrom() == null
        || request.expiresAt() == null) {
      return ResponseEntity.badRequest().build();
    }
    try {
      HoistException created =
          hoistExceptionRegistry.approve(
              request.icao24(),
              request.turbineGsrnId(),
              Instant.parse(request.validFrom().trim()),
              Instant.parse(request.expiresAt().trim()),
              supervisor.getName(),
              request.reason());
      return ResponseEntity.ok(created);
    } catch (DateTimeParseException | IllegalArgumentException ex) {
      return ResponseEntity.badRequest().build();
    }
  }

  /** Revokes a hoist exception before its scheduled expiry (Sub-Task 2.6.4). */
  @DeleteMapping("/hoist-exceptions/{id}")
  public ResponseEntity<Void> revokeHoistException(@PathVariable String id) {
    return hoistExceptionRegistry.revoke(id)
        ? ResponseEntity.noContent().build()
        : ResponseEntity.notFound().build();
  }

  /**
   * Imports a Danish Energy Agency CSV register export and returns full row accounting ({@code
   * loadedCount + rejectedCount == totalRows}) with a reason for each rejected row.
   */
  @PostMapping("/import")
  public ResponseEntity<TurbineImportSummary> importCsv(@RequestBody TurbineImportRequest request) {
    if (request == null || request.csvContent() == null) {
      return ResponseEntity.badRequest().build();
    }
    String source =
        (request.source() == null || request.source().isBlank())
            ? ObstacleCatalogService.DEFAULT_SOURCE
            : request.source().trim();
    LocalDate date;
    try {
      date =
          (request.registerDate() == null || request.registerDate().isBlank())
              ? ObstacleCatalogService.DEFAULT_SAMPLE_DATE
              : LocalDate.parse(request.registerDate().trim());
    } catch (DateTimeParseException ex) {
      return ResponseEntity.badRequest().build();
    }

    TurbineImportReport report = catalogService.importDeaCsv(request.csvContent(), source, date);
    clearanceService.refreshIndex();
    return ResponseEntity.ok(
        new TurbineImportSummary(
            report.source(),
            report.registerDate().toString(),
            report.totalRows(),
            report.loaded().size(),
            report.rejected().size(),
            report.rejected()));
  }

  private static ClearanceMargins buildMargins(Double horizMarginM, Double vertMarginM) {
    ClearanceMargins defaults = ClearanceMargins.defaultOffshore();
    double h = horizMarginM != null ? horizMarginM : defaults.horizontalMarginMetres();
    double v = vertMarginM != null ? vertMarginM : defaults.verticalMarginMetres();
    return new ClearanceMargins(
        h,
        v,
        Math.max(defaults.searchRadiusMetres(), h * 4.0),
        defaults.conservativeMissingFoundationAllowanceMetres());
  }

  public record HoistExceptionRequest(
      String icao24,
      String turbineGsrnId,
      String validFrom,
      String expiresAt,
      String reason) {}

  public record TurbineCatalogResponse(
      String source, String registerDate, int count, List<WindTurbine> turbines) {}

  public record TurbineGeometryResponse(
      String source,
      String registerDate,
      int count,
      int missingFoundationCount,
      List<TurbineObstacleGeometry> geometries) {}

  public record TurbineImportRequest(String csvContent, String source, String registerDate) {}

  public record TurbineImportSummary(
      String source,
      String registerDate,
      int totalRows,
      int loadedCount,
      int rejectedCount,
      List<RejectedTurbineRow> rejected) {}
}
