package dk.helitrack.application.surveillance;

import dk.helitrack.domain.model.PositionReport;
import java.util.List;

/**
 * Outbound port for atomically and idempotently persisting a batch of validated {@link
 * PositionReport} records keyed by the natural key {@code (icao24, source_id,
 * time_of_applicability)} (Sub-Task 2.1.3, HT-EVT-02).
 */
public interface PositionReportBatchStore {

  /**
   * Persists all reports in {@code reports} inside a single atomic transaction, silently ignoring
   * any report whose natural key {@code (icao24, source_id, time_of_applicability)} already exists.
   *
   * @param reports ordered batch of validated position reports
   * @return exact counts of attempted, newly inserted, and deduplicated rows
   */
  BatchPersistResult persistBatch(List<PositionReport> reports);

  /** Outcome counters for one atomic batch write. */
  record BatchPersistResult(int attempted, int inserted, int deduplicated) {
    public static final BatchPersistResult EMPTY = new BatchPersistResult(0, 0, 0);

    public BatchPersistResult {
      if (attempted < 0 || inserted < 0 || deduplicated < 0) {
        throw new IllegalArgumentException("BatchPersistResult counts must be non-negative");
      }
      if (inserted + deduplicated != attempted) {
        throw new IllegalArgumentException(
            "inserted (" + inserted + ") + deduplicated (" + deduplicated + ") != attempted (" + attempted + ")");
      }
    }
  }
}
