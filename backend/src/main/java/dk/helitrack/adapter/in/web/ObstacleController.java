package dk.helitrack.adapter.in.web;

import dk.helitrack.application.obstacle.ObstacleCatalogService;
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
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoint exposing offshore wind turbine obstacle data, computed 3D tip-height geometry,
 * source attribution, register date, and DEA CSV import accounting (Sub-Tasks 2.6.1 & 2.6.2; {@code
 * HT-OBS-02}).
 */
@RestController
@RequestMapping("/api/v1/obstacles/turbines")
public class ObstacleController {

  private final ObstacleCatalogService catalogService;

  public ObstacleController(ObstacleCatalogService catalogService) {
    this.catalogService = catalogService;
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
