package dk.helitrack.adapter.in.web;

import dk.helitrack.application.obstacle.ObstacleCatalogService;
import dk.helitrack.application.obstacle.ObstacleClearanceService;
import dk.helitrack.domain.obstacle.ClearanceMargins;
import dk.helitrack.domain.obstacle.ObstacleClearanceResult;
import dk.helitrack.domain.obstacle.RejectedTurbineRow;
import dk.helitrack.domain.obstacle.TurbineImportReport;
import dk.helitrack.domain.obstacle.TurbineObstacleGeometry;
import dk.helitrack.domain.obstacle.WindTurbine;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoint exposing offshore wind turbine obstacle data, computed 3D tip-height geometry,
 * 3D clearance evaluation, source attribution, register date, and DEA CSV import accounting
 * (Sub-Tasks 2.6.1–2.6.3; {@code HT-OBS-01}, {@code HT-OBS-02}).
 */
@RestController
@RequestMapping("/api/v1/obstacles/turbines")
public class ObstacleController {

  private final ObstacleCatalogService catalogService;
  private final ObstacleClearanceService clearanceService;

  public ObstacleController(
      ObstacleCatalogService catalogService, ObstacleClearanceService clearanceService) {
    this.catalogService = catalogService;
    this.clearanceService = clearanceService;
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
      ClearanceMargins defaults = ClearanceMargins.defaultOffshore();
      double h = horizMarginM != null ? horizMarginM : defaults.horizontalMarginMetres();
      double v = vertMarginM != null ? vertMarginM : defaults.verticalMarginMetres();
      ClearanceMargins margins =
          new ClearanceMargins(
              h,
              v,
              Math.max(defaults.searchRadiusMetres(), h * 4.0),
              defaults.conservativeMissingFoundationAllowanceMetres());
      return ResponseEntity.ok(clearanceService.evaluateTrack(lat, lon, altMslM, margins));
    } catch (IllegalArgumentException ex) {
      return ResponseEntity.badRequest().build();
    }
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
