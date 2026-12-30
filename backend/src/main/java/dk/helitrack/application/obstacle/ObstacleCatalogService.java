package dk.helitrack.application.obstacle;

import dk.helitrack.domain.obstacle.DeaTurbineRegisterParser;
import dk.helitrack.domain.obstacle.TurbineImportReport;
import dk.helitrack.domain.obstacle.WindTurbine;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * Application service managing Danish Energy Agency turbine register imports and obstacle catalog
 * queries (Sub-Task 2.6.1; {@code HT-OBS-02}).
 */
public class ObstacleCatalogService {

  public static final String DEFAULT_SOURCE = "Danish Energy Agency (Energistyrelsen)";
  public static final LocalDate DEFAULT_SAMPLE_DATE = LocalDate.of(2026, 5, 15);
  private static final String SAMPLE_RESOURCE = "/obstacles/dea-offshore-turbines-sample.csv";

  private final ObstacleRepository repository;

  public ObstacleCatalogService(ObstacleRepository repository) {
    this.repository = Objects.requireNonNull(repository, "repository must not be null");
  }

  /**
   * Parses a DEA turbine register CSV, persists all validated rows, and returns the full accounting
   * report ({@code loaded + rejected == totalRows}).
   */
  public TurbineImportReport importDeaCsv(
      String csvContent, String source, LocalDate registerDate) {
    TurbineImportReport report =
        DeaTurbineRegisterParser.parseCsv(csvContent, source, registerDate);
    if (!report.loaded().isEmpty()) {
      repository.saveAll(report.loaded());
    }
    return report;
  }

  /** Parses the bundled DEA sample register in memory without mutating the database. */
  public List<WindTurbine> readSampleTurbines() {
    try (InputStream in = getClass().getResourceAsStream(SAMPLE_RESOURCE)) {
      if (in == null) {
        throw new IllegalStateException("Bundled DEA sample register missing: " + SAMPLE_RESOURCE);
      }
      String csv = new String(in.readAllBytes(), StandardCharsets.UTF_8);
      return DeaTurbineRegisterParser.parseCsv(csv, DEFAULT_SOURCE, DEFAULT_SAMPLE_DATE).loaded();
    } catch (IOException ex) {
      throw new IllegalStateException("Failed to read bundled DEA sample register", ex);
    }
  }

  /** Imports the bundled Danish offshore turbine sample register (offline stand-in). */
  public TurbineImportReport importSampleRegister() {
    try (InputStream in = getClass().getResourceAsStream(SAMPLE_RESOURCE)) {
      if (in == null) {
        throw new IllegalStateException("Bundled DEA sample register missing: " + SAMPLE_RESOURCE);
      }
      String csv = new String(in.readAllBytes(), StandardCharsets.UTF_8);
      return importDeaCsv(csv, DEFAULT_SOURCE, DEFAULT_SAMPLE_DATE);
    } catch (IOException ex) {
      throw new IllegalStateException("Failed to read bundled DEA sample register", ex);
    }
  }

  /** Returns all persisted offshore wind turbines. */
  public List<WindTurbine> listOffshoreTurbines() {
    return repository.findAllOffshore();
  }
}
