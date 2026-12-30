package dk.helitrack.domain.obstacle;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * Complete accounting report for a turbine register import (Sub-Task 2.6.1; {@code HT-OBS-02}).
 *
 * <p>Enforces the Sub-Task 2.6.1 invariant: {@code loaded.size() + rejected.size() == totalRows},
 * with a non-blank reason for every rejected row.
 */
public record TurbineImportReport(
    String source,
    LocalDate registerDate,
    int totalRows,
    List<WindTurbine> loaded,
    List<RejectedTurbineRow> rejected) {

  public TurbineImportReport {
    if (source == null || source.isBlank()) {
      throw new IllegalArgumentException("source must not be blank");
    }
    Objects.requireNonNull(registerDate, "registerDate must not be null");
    loaded = List.copyOf(Objects.requireNonNull(loaded, "loaded must not be null"));
    rejected = List.copyOf(Objects.requireNonNull(rejected, "rejected must not be null"));
    if (totalRows < 0) {
      throw new IllegalArgumentException("totalRows must be >= 0");
    }
    if (loaded.size() + rejected.size() != totalRows) {
      throw new IllegalArgumentException(
          "Row accounting mismatch: loaded ("
              + loaded.size()
              + ") + rejected ("
              + rejected.size()
              + ") != totalRows ("
              + totalRows
              + ")");
    }
  }
}
